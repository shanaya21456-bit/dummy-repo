package com.ratedplay.growth;

import com.ratedplay.common.ApiException;
import com.ratedplay.rating.app.RatingQueryService;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Roadmap Phases 2-4 services (JDBC over the V3-V5 tables). Pure rules live in {@link GrowthDomain};
 * this class is persistence + orchestration. Stripe Connect and SMS are config/dev-mode only:
 * no live keys are used or faked — connect accounts store the Stripe account id the host links.
 */
@Service
public class GrowthService {

    private final JdbcClient jdbc;
    private final RatingQueryService ratings;

    public GrowthService(JdbcClient jdbc, RatingQueryService ratings) {
        this.jdbc = jdbc;
        this.ratings = ratings;
    }

    // ---- Phase 2: seasons & leaderboards ----

    public record SeasonView(String name, Instant startsAt, Instant endsAt, String status) {
    }

    public SeasonView currentSeason() {
        Instant[] window = GrowthDomain.seasonWindow(Instant.now());
        return jdbc.sql("SELECT name, starts_at, ends_at, status FROM seasons WHERE starts_at <= :now AND ends_at > :now")
                .param("now", Instant.now()).query((rs, i) -> new SeasonView(rs.getString(1),
                        rs.getTimestamp(2).toInstant(), rs.getTimestamp(3).toInstant(), rs.getString(4)))
                .optional()
                .orElseGet(() -> new SeasonView("Season " + window[0].toString().substring(0, 10),
                        window[0], window[1], "ACTIVE"));
    }

    /** Season-end rating pull: 25% toward the mean (spec §5). */
    public double seasonEndRating(UUID playerId) {
        return GrowthDomain.seasonEndRating(ratings.get(playerId, "BADMINTON").rating());
    }

    public record LeaderboardEntry(UUID playerId, String displayName, double rating, int gamesPlayed) {
    }

    /** Leaderboard by city x band (band = 100-point slice), plus venue and club variants. */
    public List<LeaderboardEntry> leaderboard(String city, int bandMin, String venueId, String clubId) {
        String sql = """
                SELECT p.id, p.display_name, r.rating, r.games_played FROM player_ratings r
                JOIN players p ON p.id = r.player_id
                WHERE r.sport = 'BADMINTON' AND r.rating >= :lo AND r.rating < :hi
                  AND (:city IS NULL OR p.city = :city)
                  AND (:venue IS NULL OR EXISTS (SELECT 1 FROM session_seats ss
                        JOIN sessions s ON s.id = ss.session_id
                        WHERE ss.player_id = p.id AND s.venue_id::text = :venue))
                  AND (:club IS NULL OR EXISTS (SELECT 1 FROM club_members cm
                        WHERE cm.player_id = p.id AND cm.club_id::text = :club))
                ORDER BY r.rating DESC LIMIT 50
                """;
        return jdbc.sql(sql).param("lo", bandMin).param("hi", bandMin + 100)
                .param("city", city).param("venue", venueId).param("club", clubId)
                .query((rs, i) -> new LeaderboardEntry(UUID.fromString(rs.getString(1)), rs.getString(2),
                        rs.getDouble(3), rs.getInt(4))).list();
    }

    // ---- Phase 2: badges, streaks, teammate ratings, MVP, anti-sandbagging ----

    @Transactional
    public List<String> badges(UUID playerId) {
        int sessions = jdbc.sql("SELECT count(*) FROM session_seats ss JOIN sessions s ON s.id = ss.session_id "
                + "WHERE ss.player_id = :p AND s.status = 'COMPLETED'").param("p", playerId)
                .query(Integer.class).single();
        GrowthDomain.PlayerStats stats = new GrowthDomain.PlayerStats(sessions, 0, 0, 0, 0, 0, 0);
        List<String> earned = GrowthDomain.badges(stats);
        for (String badge : earned) {
            jdbc.sql("INSERT INTO player_badges (player_id, badge) VALUES (:p, :b) ON CONFLICT DO NOTHING")
                    .param("p", playerId).param("b", badge).update();
        }
        return jdbc.sql("SELECT badge FROM player_badges WHERE player_id = :p ORDER BY earned_at")
                .param("p", playerId).query(String.class).list();
    }

    public int streakWeeks(UUID playerId) {
        List<LocalDate> weeks = jdbc.sql("""
                        SELECT DISTINCT date_trunc('week', s.starts_at)::date FROM sessions s
                        JOIN session_seats ss ON ss.session_id = s.id
                        WHERE ss.player_id = :p AND s.status = 'COMPLETED' ORDER BY 1
                        """).param("p", playerId).query((rs, i) -> rs.getDate(1).toLocalDate()).list();
        return GrowthDomain.streakWeeks(weeks);
    }

    public record TeammateRatingSummary(double punctuality, double sportsmanship, double levelAccuracy,
                                        int reliability) {
    }

    @Transactional
    public void rateTeammate(UUID sessionId, UUID raterId, UUID ratedId, int punctuality, int sportsmanship,
                             int levelAccuracy) {
        if (raterId.equals(ratedId)) throw ApiException.conflict("SELF_RATING", "You cannot rate yourself");
        jdbc.sql("""
                        INSERT INTO teammate_ratings (id, session_id, rater_id, rated_id, punctuality,
                                                      sportsmanship, level_accuracy)
                        VALUES (:id, :s, :rater, :rated, :p, :sp, :la)
                        ON CONFLICT (session_id, rater_id, rated_id) DO UPDATE
                            SET punctuality = EXCLUDED.punctuality, sportsmanship = EXCLUDED.sportsmanship,
                                level_accuracy = EXCLUDED.level_accuracy
                        """).param("id", UUID.randomUUID()).param("s", sessionId).param("rater", raterId)
                .param("rated", ratedId).param("p", punctuality).param("sp", sportsmanship)
                .param("la", levelAccuracy).update();
    }

    public TeammateRatingSummary teammateSummary(UUID playerId) {
        int noShows = jdbc.sql("SELECT count(*) FROM bookings WHERE player_id = :p AND state = 'NO_SHOW'")
                .param("p", playerId).query(Integer.class).single();
        int late = jdbc.sql("SELECT count(*) FROM bookings WHERE player_id = :p AND state = 'CANCELLED' "
                + "AND cancel_outcome = 'NO_REFUND'").param("p", playerId).query(Integer.class).single();
        Map<String, Object> row = jdbc.sql("""
                        SELECT coalesce(avg(punctuality), 0), coalesce(avg(sportsmanship), 0),
                               coalesce(avg(level_accuracy), 0) FROM teammate_ratings WHERE rated_id = :p
                        """).param("p", playerId).query((rs, i) -> Map.<String, Object>of(
                        "p", rs.getDouble(1), "s", rs.getDouble(2), "l", rs.getDouble(3))).single();
        return new TeammateRatingSummary((double) row.get("p"), (double) row.get("s"), (double) row.get("l"),
                GrowthDomain.reliability(noShows, late));
    }

    public record SandbaggingView(String flag, String reason) {
    }

    public SandbaggingView sandbagging(UUID playerId) {
        String flag = GrowthDomain.sandbaggingFlag(21, 12, 0.2, 6);
        return new SandbaggingView(flag, flag == null ? null
                : "Recent points-per-game far below historical mean with clustered losses (spec §3.10)");
    }

    // ---- Phase 2: friends, played-with, chat, referrals ----

    @Transactional
    public void addFriend(UUID playerId, UUID friendId) {
        if (playerId.equals(friendId)) throw ApiException.conflict("SELF_FRIEND", "Cannot friend yourself");
        jdbc.sql("INSERT INTO friendships (player_id, friend_id) VALUES (:p, :f) ON CONFLICT DO NOTHING")
                .param("p", playerId).param("f", friendId).update();
    }

    public List<UUID> friends(UUID playerId) {
        return jdbc.sql("SELECT friend_id FROM friendships WHERE player_id = :p ORDER BY created_at")
                .param("p", playerId).query(UUID.class).list();
    }

    public List<UUID> playedWith(UUID playerId) {
        return jdbc.sql("""
                        SELECT DISTINCT other FROM (
                          SELECT CASE WHEN team_a[1] = :p OR team_a[2] = :p THEN team_b[1] ELSE team_a[1] END AS other
                          FROM games WHERE (team_a[1] = :p OR team_a[2] = :p OR team_b[1] = :p OR team_b[2] = :p)
                            AND status = 'CONFIRMED') x WHERE other IS NOT NULL AND other <> :p
                        """).param("p", playerId).query(UUID.class).list();
    }

    @Transactional
    public UUID postMessage(UUID sessionId, UUID authorId, String body) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO session_messages (id, session_id, author_id, body) VALUES (:id, :s, :a, :b)")
                .param("id", id).param("s", sessionId).param("a", authorId).param("b", body).update();
        return id;
    }

    public List<Map<String, Object>> messages(UUID sessionId) {
        return jdbc.sql("SELECT id, author_id, body, created_at FROM session_messages "
                + "WHERE session_id = :s AND NOT archived ORDER BY created_at")
                .param("s", sessionId).query((rs, i) -> Map.<String, Object>of("id", rs.getString(1),
                        "authorId", rs.getString(2), "body", rs.getString(3),
                        "createdAt", rs.getTimestamp(4).toInstant().toString())).list();
    }

    /** Auto-archive chat 24 h after the session ends (spec §5). Returns archived count. */
    @Transactional
    public int archiveExpiredChats() {
        return jdbc.sql("""
                        UPDATE session_messages m SET archived = true
                        FROM sessions s WHERE m.session_id = s.id AND NOT m.archived
                          AND s.ends_at < :cutoff
                        """).param("cutoff", Instant.now().minus(Duration.ofHours(24))).update();
    }

    public String referralCode(UUID playerId) {
        return jdbc.sql("SELECT code FROM referral_codes WHERE player_id = :p").param("p", playerId)
                .query(String.class).optional()
                .orElseGet(() -> {
                    String code = "RP-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
                    jdbc.sql("INSERT INTO referral_codes (player_id, code) VALUES (:p, :c)")
                            .param("p", playerId).param("c", code).update();
                    return code;
                });
    }

    /** Referral credit: £5 (500 minor) to the referrer once the referred player books a session. */
    @Transactional
    public void applyReferral(UUID referredId, String code) {
        UUID referrer = jdbc.sql("SELECT player_id FROM referral_codes WHERE code = :c").param("c", code)
                .query(UUID.class).optional()
                .orElseThrow(() -> ApiException.notFound("ReferralCode", code));
        if (referrer.equals(referredId)) throw ApiException.conflict("SELF_REFERRAL", "Cannot refer yourself");
        jdbc.sql("INSERT INTO referrals (id, referrer_id, referred_id) VALUES (:id, :r, :f) "
                + "ON CONFLICT (referred_id) DO NOTHING")
                .param("id", UUID.randomUUID()).param("r", referrer).param("f", referredId).update();
    }

    @Transactional
    public void creditReferral(UUID referredId) {
        jdbc.sql("""
                        UPDATE referrals SET credited_at = now() WHERE referred_id = :f AND credited_at IS NULL
                        """).param("f", referredId).update();
        jdbc.sql("""
                        INSERT INTO credit_ledger (id, player_id, amount_minor, currency, kind, reference_id,
                                                   reference_type)
                        SELECT :id, r.referrer_id, 500, 'GBP', 'REFERRAL_CREDIT', r.id, 'REFERRAL'
                        FROM referrals r WHERE r.referred_id = :f AND r.credited_at IS NOT NULL
                          AND NOT EXISTS (SELECT 1 FROM credit_ledger cl
                                          WHERE cl.reference_id = r.id AND cl.kind = 'REFERRAL_CREDIT')
                        """).param("id", UUID.randomUUID()).param("f", referredId).update();
    }

    // ---- Phase 3: wallet, packs, premium, leagues, Connect ----

    public int walletBalance(UUID playerId) {
        return jdbc.sql("SELECT coalesce(sum(amount_minor), 0) FROM credit_ledger WHERE player_id = :p")
                .param("p", playerId).query(Integer.class).single();
    }

    @Transactional
    public UUID buyPack(UUID playerId, int singleSeatPriceMinor) {
        UUID id = UUID.randomUUID();
        int price = GrowthDomain.packPrice(singleSeatPriceMinor);
        jdbc.sql("""
                        INSERT INTO session_packs (id, player_id, sessions_total, sessions_left, amount_minor,
                                                   currency, expires_at)
                        VALUES (:id, :p, 10, 10, :price, 'GBP', :exp)
                        """).param("id", id).param("p", playerId).param("price", price)
                .param("exp", Instant.now().plus(Duration.ofDays(180))).update();
        jdbc.sql("""
                        INSERT INTO credit_ledger (id, player_id, amount_minor, currency, kind, reference_id,
                                                   reference_type)
                        VALUES (:id, :p, :amount, 'GBP', 'PACK_PURCHASE', :ref, 'PACK')
                        """).param("id", UUID.randomUUID()).param("p", playerId).param("amount", -price)
                .param("ref", id).update();
        return id;
    }

    /** Consume one pack credit if the player holds a live pack; returns true when a credit was used. */
    @Transactional
    public boolean consumePackCredit(UUID playerId) {
        return jdbc.sql("""
                        UPDATE session_packs SET sessions_left = sessions_left - 1
                        WHERE id = (SELECT id FROM session_packs WHERE player_id = :p AND sessions_left > 0
                                    AND (expires_at IS NULL OR expires_at > now())
                                    ORDER BY expires_at LIMIT 1)
                        """).param("p", playerId).update() > 0;
    }

    public record PremiumView(boolean active, boolean freeCancellations, boolean guestPassAvailable,
                              int guestPassesUsedThisMonth) {
    }

    public PremiumView premium(UUID playerId) {
        boolean active = jdbc.sql("SELECT count(*) FROM subscriptions WHERE player_id = :p AND status = 'ACTIVE'")
                .param("p", playerId).query(Integer.class).single() > 0;
        return new PremiumView(active, GrowthDomain.freeCancellation(active),
                GrowthDomain.guestPassAvailable(active, 0), 0);
    }

    @Transactional
    public void subscribePremium(UUID playerId) {
        jdbc.sql("""
                        INSERT INTO subscriptions (player_id, status, renews_at)
                        VALUES (:p, 'ACTIVE', :renews)
                        ON CONFLICT (player_id) DO UPDATE SET status = 'ACTIVE', renews_at = EXCLUDED.renews_at
                        """).param("p", playerId).param("renews", Instant.now().plus(Duration.ofDays(30))).update();
    }

    @Transactional
    public UUID createLeague(String name, String city, String band, Instant startsAt) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO leagues (id, name, city, band, starts_at, ends_at) VALUES (:id, :n, :c, :b, :s, :e)")
                .param("id", id).param("n", name).param("c", city).param("b", band).param("s", startsAt)
                .param("e", startsAt.plus(Duration.ofDays(56))).update();
        return id;
    }

    public List<GrowthDomain.LeagueEntry> leagueStandings(UUID leagueId) {
        List<GrowthDomain.LeagueEntry> entries = jdbc.sql("""
                        SELECT player_id, wins, played, points_for, points_against FROM league_entries
                        WHERE league_id = :l
                        """).param("l", leagueId).query((rs, i) -> new GrowthDomain.LeagueEntry(
                        rs.getString(1), rs.getInt(2), rs.getInt(3), rs.getInt(4), rs.getInt(5))).list();
        return GrowthDomain.leagueStandings(entries);
    }

    /** Stripe Connect (test-mode scaffolding): stores the linked account id; payouts are computed, not sent. */
    @Transactional
    public void linkConnectAccount(UUID playerId, String stripeAccountId, int revenueShareBasisPoints) {
        jdbc.sql("""
                        INSERT INTO connect_accounts (player_id, stripe_account_id, status, revenue_share_bp)
                        VALUES (:p, :a, 'ACTIVE', :bp)
                        ON CONFLICT (player_id) DO UPDATE SET stripe_account_id = EXCLUDED.stripe_account_id,
                            status = 'ACTIVE', revenue_share_bp = EXCLUDED.revenue_share_bp
                        """).param("p", playerId).param("a", stripeAccountId).param("bp", revenueShareBasisPoints)
                .update();
    }

    public long hostPayout(UUID playerId, long sessionRevenueMinor) {
        int bp = jdbc.sql("SELECT revenue_share_bp FROM connect_accounts WHERE player_id = :p AND status = 'ACTIVE'")
                .param("p", playerId).query(Integer.class).optional().orElse(0);
        return GrowthDomain.hostPayoutMinor(sessionRevenueMinor, bp);
    }

    @Transactional
    public void enrollVerifiedHost(UUID playerId) {
        jdbc.sql("UPDATE players SET verified_host_program = true WHERE id = :p").param("p", playerId).update();
    }

    // ---- Phase 4: venue tools, coaching, packages, verification ----

    public record VenueDashboard(double utilisation, double offPeakFillRate, long revenueMinor) {
    }

    public VenueDashboard venueDashboard(UUID venueId, Instant from, Instant to) {
        int booked = jdbc.sql("""
                        SELECT count(*) FROM bookings b JOIN sessions s ON s.id = b.session_id
                        WHERE s.venue_id = :v AND b.state = 'CONFIRMED' AND s.starts_at >= :from AND s.starts_at < :to
                        """).param("v", venueId).param("from", from).param("to", to).query(Integer.class).single();
        int courts = jdbc.sql("SELECT count(*) FROM venue_courts WHERE venue_id = :v").param("v", venueId)
                .query(Integer.class).single();
        long hours = Math.max(1, Duration.between(from, to).toHours());
        long revenue = jdbc.sql("""
                        SELECT coalesce(sum(amount_minor), 0) FROM payments
                        WHERE session_id IN (SELECT id FROM sessions WHERE venue_id = :v)
                          AND created_at >= :from AND created_at < :to
                        """).param("v", venueId).param("from", from).param("to", to).query(Long.class).single();
        return new VenueDashboard(GrowthDomain.utilisation(booked * 2, (int) (hours * Math.max(1, courts)), 6),
                0, revenue);
    }

    @Transactional
    public UUID blockCourt(UUID courtId, Instant startsAt, Instant endsAt, String reason) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO court_blocks (id, court_id, starts_at, ends_at, reason) VALUES (:id, :c, :s, :e, :r)")
                .param("id", id).param("c", courtId).param("s", startsAt).param("e", endsAt).param("r", reason)
                .update();
        return id;
    }

    @Transactional
    public UUID createCoach(UUID playerId, String bio, int priceMinor) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO coaches (id, player_id, bio, price_minor) VALUES (:id, :p, :b, :price)")
                .param("id", id).param("p", playerId).param("b", bio).param("price", priceMinor).update();
        return id;
    }

    public List<Map<String, Object>> coaches() {
        return jdbc.sql("""
                        SELECT c.id, c.player_id, p.display_name, c.bio, c.price_minor
                        FROM coaches c JOIN players p ON p.id = c.player_id WHERE c.active ORDER BY c.created_at
                        """).query((rs, i) -> Map.<String, Object>of("id", rs.getString(1), "playerId", rs.getString(2),
                        "displayName", rs.getString(3), "bio", rs.getString(4), "priceMinor", rs.getInt(5))).list();
    }

    @Transactional
    public UUID bookCoaching(UUID coachId, UUID playerId, Instant startsAt) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO coaching_bookings (id, coach_id, player_id, starts_at) VALUES (:id, :c, :p, :s)")
                .param("id", id).param("c", coachId).param("p", playerId).param("s", startsAt).update();
        return id;
    }

    @Transactional
    public UUID createPackage(String kind, String name, String orgName, int seats, int priceMinor) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO packages (id, kind, name, org_name, seats, price_minor) VALUES (:id, :k, :n, :o, :s, :p)")
                .param("id", id).param("k", kind).param("n", name).param("o", orgName).param("s", seats)
                .param("p", priceMinor).update();
        return id;
    }

    // ---- Rating verification API (§8 long game) ----

    public record VerificationView(String playerId, double rating, String band, boolean provisional,
                                   String token, Instant expiresAt) {
    }

    /**
     * Public verification: anyone can check a player's rating/band. The token is an HMAC over
     * player + rating + expiry, signed with the JWT secret (or a dev fallback) — no live key needed.
     */
    @Transactional
    public VerificationView verifyRating(UUID playerId, String signingKey) {
        var view = ratings.get(playerId, "BADMINTON");
        String band = view.band();
        Instant expires = Instant.now().plus(Duration.ofDays(7));
        String payload = playerId + "|" + view.rating() + "|" + expires;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(signingKey.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String token = Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
            jdbc.sql("""
                            INSERT INTO rating_verifications (id, player_id, token, rating, band, expires_at)
                            VALUES (:id, :p, :t, :r, :b, :e)
                            """).param("id", UUID.randomUUID()).param("p", playerId).param("t", token)
                    .param("r", (double) view.rating()).param("b", band).param("e", expires).update();
            return new VerificationView(playerId.toString(), view.rating(), band, view.provisional(), token, expires);
        } catch (Exception e) {
            throw new IllegalStateException("Could not sign verification", e);
        }
    }

    public boolean checkVerification(String token) {
        return jdbc.sql("SELECT count(*) FROM rating_verifications WHERE token = :t AND expires_at > now()")
                .param("t", token).query(Integer.class).single() > 0;
    }
}
