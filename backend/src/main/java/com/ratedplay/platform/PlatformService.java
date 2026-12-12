package com.ratedplay.platform;

import com.ratedplay.booking.BookingRepository;
import com.ratedplay.common.ApiException;
import com.ratedplay.common.Jdbc;
import com.ratedplay.discovery.SessionCard;
import com.ratedplay.player.PlayerRepository;
import com.ratedplay.rating.app.RatingQueryService;
import com.ratedplay.rating.engine.Band;
import com.ratedplay.rating.engine.EligibilityPolicy;
import com.ratedplay.session.SessionMode;
import com.ratedplay.session.SessionRepository;
import com.ratedplay.session.SessionRow;
import com.ratedplay.session.SessionStatus;
import com.ratedplay.venue.VenueRepository;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Phase 1 endpoints the app already expects: profile, my games, head-to-head, venues, clubs,
 * session requests (auto-create at 4 committed players, spec §4.2) and push-device registration.
 */
@Service
public class PlatformService {

    public static final int REQUEST_THRESHOLD = 4;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcClient jdbc;
    private final RatingQueryService ratings;
    private final EligibilityPolicy eligibility;
    private final SessionRepository sessions;
    private final BookingRepository bookings;
    private final PlayerRepository players;
    private final VenueRepository venues;
    private final Clock clock;

    public PlatformService(JdbcClient jdbc, RatingQueryService ratings, EligibilityPolicy eligibility,
                           SessionRepository sessions, BookingRepository bookings, PlayerRepository players,
                           VenueRepository venues, Clock clock) {
        this.jdbc = jdbc;
        this.ratings = ratings;
        this.eligibility = eligibility;
        this.sessions = sessions;
        this.bookings = bookings;
        this.players = players;
        this.venues = venues;
        this.clock = clock;
    }

    // ---- profile ----

    @Transactional(readOnly = true)
    public Views.Me me(UUID playerId) {
        return jdbc.sql("""
                        SELECT p.display_name, p.city, p.verified_host,
                               EXISTS (SELECT 1 FROM player_rating_seeds s WHERE s.player_id = p.id) AS onboarded
                        FROM players p WHERE p.id = :id
                        """).param("id", playerId)
                .query((rs, i) -> new Views.Me(playerId, rs.getString("display_name"), rs.getString("city"),
                        rs.getBoolean("onboarded"), rs.getBoolean("verified_host")))
                .optional().orElseThrow(() -> ApiException.notFound("Player", playerId));
    }

    @Transactional(readOnly = true)
    public Views.PlayerProfile player(UUID playerId, String sport) {
        var row = jdbc.sql("SELECT display_name, reliability FROM players WHERE id = :id").param("id", playerId)
                .query((rs, i) -> new Object[]{rs.getString("display_name"), rs.getInt("reliability")})
                .optional().orElseThrow(() -> ApiException.notFound("Player", playerId));
        String name = row[0] == null ? "Player" : (String) row[0];
        return new Views.PlayerProfile(playerId, name, ratings.get(playerId, sport), (Integer) row[1]);
    }

    @Transactional(readOnly = true)
    public List<Views.HeadToHead> headToHead(UUID playerId) {
        Map<UUID, int[]> acc = new HashMap<>(); // againstPlayed, againstWon, withPlayed, withWon
        jdbc.sql("""
                        SELECT team_a_p1, team_a_p2, team_b_p1, team_b_p2, score_a, score_b FROM games
                        WHERE status = 'CONFIRMED'
                          AND :p IN (team_a_p1, team_a_p2, team_b_p1, team_b_p2)
                        """).param("p", playerId)
                .query((rs, i) -> {
                    UUID a1 = Jdbc.uuid(rs, "team_a_p1"), a2 = Jdbc.uuid(rs, "team_a_p2");
                    UUID b1 = Jdbc.uuid(rs, "team_b_p1"), b2 = Jdbc.uuid(rs, "team_b_p2");
                    boolean onA = playerId.equals(a1) || playerId.equals(a2);
                    boolean won = onA ? rs.getInt("score_a") > rs.getInt("score_b")
                            : rs.getInt("score_b") > rs.getInt("score_a");
                    UUID partner = onA ? (playerId.equals(a1) ? a2 : a1) : (playerId.equals(b1) ? b2 : b1);
                    int[] with = acc.computeIfAbsent(partner, k -> new int[4]);
                    with[2]++;
                    if (won) with[3]++;
                    for (UUID opp : onA ? List.of(b1, b2) : List.of(a1, a2)) {
                        int[] against = acc.computeIfAbsent(opp, k -> new int[4]);
                        against[0]++;
                        if (won) against[1]++;
                    }
                    return null;
                }).list();
        Map<UUID, String> names = players.names(acc.keySet());
        return acc.entrySet().stream()
                .map(e -> new Views.HeadToHead(e.getKey(), names.getOrDefault(e.getKey(), "Player"),
                        new Views.Record3(e.getValue()[0], e.getValue()[1]),
                        new Views.Record3(e.getValue()[2], e.getValue()[3])))
                .sorted(Comparator.comparingInt(
                        (Views.HeadToHead h) -> h.against().played() + h.with().played()).reversed())
                .toList();
    }

    // ---- session detail / my games ----

    @Transactional(readOnly = true)
    public Views.SessionDetail sessionDetail(UUID sessionId, UUID me) {
        SessionRow s = sessions.find(sessionId).orElseThrow(() -> ApiException.notFound("Session", sessionId));
        return detail(s, me);
    }

    @Transactional(readOnly = true)
    public List<Views.MyGame> myGames(UUID me) {
        List<UUID> ids = jdbc.sql("""
                        SELECT s.id FROM sessions s
                        WHERE s.host_id = :me
                           OR EXISTS (SELECT 1 FROM bookings b WHERE b.session_id = s.id AND b.player_id = :me
                                      AND b.state IN ('PENDING_PAYMENT','CONFIRMED','CHECKED_IN'))
                           OR EXISTS (SELECT 1 FROM session_seats ss WHERE ss.session_id = s.id AND ss.player_id = :me)
                        ORDER BY s.starts_at DESC LIMIT 100
                        """).param("me", me).query(UUID.class).list();
        List<Views.MyGame> out = new ArrayList<>();
        for (UUID id : ids) {
            SessionRow s = sessions.find(id).orElseThrow();
            Views.MyBooking mine = myBooking(id, me);
            boolean seated = jdbc.sql("SELECT EXISTS (SELECT 1 FROM session_seats WHERE session_id=:s AND player_id=:p)")
                    .param("s", id).param("p", me).query(Boolean.class).single();
            if (mine != null || seated) {
                out.add(new Views.MyGame(mine, card(s, me), "PLAYER"));
            } else if (s.hostId().equals(me) && s.status() != SessionStatus.CANCELLED) {
                out.add(new Views.MyGame(null, card(s, me), "HOST"));
            }
        }
        return out;
    }

    private Views.SessionDetail detail(SessionRow s, UUID me) {
        boolean waitlisted = jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM waitlist_entries
                                       WHERE session_id = :s AND player_id = :p AND state = 'WAITING')
                        """).param("s", s.id()).param("p", me).query(Boolean.class).single();
        return Views.SessionDetail.of(card(s, me), s.hostId().equals(me), myBooking(s.id(), me), waitlisted);
    }

    private Views.MyBooking myBooking(UUID sessionId, UUID me) {
        return jdbc.sql("""
                        SELECT id, state, hold_expires_at FROM bookings
                        WHERE session_id = :s AND player_id = :p
                          AND state IN ('PENDING_PAYMENT','CONFIRMED','CHECKED_IN')
                        ORDER BY created_at DESC LIMIT 1
                        """).param("s", sessionId).param("p", me)
                .query((rs, i) -> new Views.MyBooking(Jdbc.uuid(rs, "id"), rs.getString("state"),
                        Jdbc.instant(rs, "hold_expires_at")))
                .optional().orElse(null);
    }

    /** Builds a discovery-style card for one session, personalised for eligibility. */
    public SessionCard card(SessionRow s, UUID me) {
        VenueRepository.Venue venue = venues.get(s.venueId());
        List<UUID> rosterIds = bookings.rosters(List.of(s.id())).getOrDefault(s.id(), List.of());
        Map<UUID, String> names = players.names(rosterIds);
        Map<UUID, com.ratedplay.rating.app.RatingView> byPlayer = new HashMap<>();
        if (!rosterIds.isEmpty()) {
            ratings.getAll(rosterIds, s.sport()).forEach(v -> byPlayer.put(v.playerId(), v));
        }
        List<SessionCard.RosterEntry> roster = rosterIds.stream()
                .map(id -> {
                    var v = byPlayer.get(id);
                    return new SessionCard.RosterEntry(id, names.getOrDefault(id, "Player"),
                            v == null ? 0 : v.rating(), v != null && v.provisional());
                }).toList();
        boolean eligible = false;
        try {
            var mine = ratings.get(me, s.sport());
            eligible = eligibility.isEligible(mine.currentRaw(), mine.peak90d(), mine.activeFloor(),
                    s.bandMin(), s.bandMax());
        } catch (ApiException notOnboarded) {
            eligible = false;
        }
        String clubName = s.clubId() == null ? null
                : jdbc.sql("SELECT name FROM clubs WHERE id = :id").param("id", s.clubId())
                        .query(String.class).optional().orElse(null);
        return new SessionCard(s.id(), s.venueId(), venue == null ? null : venue.name(), s.courtLabel(),
                s.startsAt(), s.endsAt(), Band.of(s.bandMin()).name(), s.bandMin(), s.bandMax(), s.mode().name(),
                s.priceMinor(), s.currency(), s.capacity(), s.spotsLeft(), s.hostId(), roster, eligible,
                s.status().name(), s.clubId(), clubName);
    }

    // ---- venues / devices ----

    public List<Views.VenueView> venues(String city) {
        return venues.byCity(city).stream().map(v -> new Views.VenueView(v.id(), v.name(), v.city())).toList();
    }

    @Transactional
    public void registerDevice(UUID playerId, String token, String platform) {
        jdbc.sql("""
                        INSERT INTO device_tokens (player_id, token, platform) VALUES (:p, :t, :platform)
                        ON CONFLICT (player_id, token) DO UPDATE SET platform = EXCLUDED.platform, updated_at = now()
                        """).param("p", playerId).param("t", token).param("platform", platform).update();
    }

    // ---- clubs ----

    @Transactional(readOnly = true)
    public List<Views.ClubView> clubs(UUID me) {
        return jdbc.sql("""
                        SELECT c.id, c.name, c.city, c.invite_code, c.admin_id,
                               (SELECT count(*) FROM club_members m WHERE m.club_id = c.id) AS members
                        FROM clubs c JOIN club_members mine ON mine.club_id = c.id AND mine.player_id = :me
                        ORDER BY c.name
                        """).param("me", me)
                .query((rs, i) -> clubView(rs, me)).list();
    }

    @Transactional(readOnly = true)
    public Views.ClubDetail club(UUID clubId, UUID me) {
        Views.ClubView view = jdbc.sql("""
                        SELECT c.id, c.name, c.city, c.invite_code, c.admin_id,
                               (SELECT count(*) FROM club_members m WHERE m.club_id = c.id) AS members
                        FROM clubs c WHERE c.id = :id
                        """).param("id", clubId).query((rs, i) -> clubView(rs, me)).optional()
                .orElseThrow(() -> ApiException.notFound("Club", clubId));
        boolean member = jdbc.sql("SELECT EXISTS (SELECT 1 FROM club_members WHERE club_id=:c AND player_id=:p)")
                .param("c", clubId).param("p", me).query(Boolean.class).single();
        if (!member) {
            throw ApiException.forbidden("Join the club to see it");
        }
        List<UUID> memberIds = jdbc.sql("SELECT player_id FROM club_members WHERE club_id = :c")
                .param("c", clubId).query(UUID.class).list();
        Map<UUID, String> names = players.names(memberIds);
        Map<UUID, com.ratedplay.rating.app.RatingView> byPlayer = new HashMap<>();
        if (!memberIds.isEmpty()) {
            ratings.getAll(memberIds, "BADMINTON").forEach(v -> byPlayer.put(v.playerId(), v));
        }
        List<SessionCard.RosterEntry> members = memberIds.stream()
                .map(id -> {
                    var v = byPlayer.get(id);
                    return new SessionCard.RosterEntry(id, names.getOrDefault(id, "Player"),
                            v == null ? 0 : v.rating(), v != null && v.provisional());
                })
                .sorted(Comparator.comparingInt(SessionCard.RosterEntry::rating).reversed()).toList();
        List<SessionCard> clubSessions = jdbc.sql("""
                        SELECT id FROM sessions WHERE club_id = :c AND status IN ('OPEN','FULL','IN_PROGRESS')
                        ORDER BY starts_at
                        """).param("c", clubId).query(UUID.class).list().stream()
                .map(id -> card(sessions.find(id).orElseThrow(), me)).toList();
        return new Views.ClubDetail(view.id(), view.name(), view.city(), view.memberCount(), view.inviteCode(),
                view.isAdmin(), members, clubSessions);
    }

    @Transactional
    public Views.ClubView createClub(UUID me, String name, String city) {
        if (name == null || name.trim().length() < 3) {
            throw ApiException.unprocessable("INVALID_NAME", "Give the club a name of at least 3 characters");
        }
        UUID id = UUID.randomUUID();
        String code = inviteCode();
        jdbc.sql("INSERT INTO clubs (id, name, city, admin_id, invite_code) VALUES (:id, :n, :city, :admin, :code)")
                .param("id", id).param("n", name.trim()).param("city", city.trim()).param("admin", me)
                .param("code", code).update();
        jdbc.sql("INSERT INTO club_members (club_id, player_id, role) VALUES (:c, :p, 'ADMIN')")
                .param("c", id).param("p", me).update();
        return new Views.ClubView(id, name.trim(), city.trim(), 1, code, true);
    }

    @Transactional
    public Views.ClubView joinClub(UUID me, String inviteCode) {
        UUID clubId = jdbc.sql("SELECT id FROM clubs WHERE invite_code = :code")
                .param("code", inviteCode == null ? "" : inviteCode.trim().toUpperCase())
                .query(UUID.class).optional()
                .orElseThrow(() -> ApiException.notFound("Club with invite code", inviteCode));
        jdbc.sql("INSERT INTO club_members (club_id, player_id) VALUES (:c, :p) ON CONFLICT DO NOTHING")
                .param("c", clubId).param("p", me).update();
        return clubs(me).stream().filter(c -> c.id().equals(clubId)).findFirst().orElseThrow();
    }

    private Views.ClubView clubView(java.sql.ResultSet rs, UUID me) throws java.sql.SQLException {
        return new Views.ClubView(Jdbc.uuid(rs, "id"), rs.getString("name"), rs.getString("city"),
                rs.getInt("members"), rs.getString("invite_code"), me.equals(Jdbc.uuid(rs, "admin_id")));
    }

    private static String inviteCode() {
        String alphabet = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
        StringBuilder sb = new StringBuilder(6);
        for (int i = 0; i < 6; i++) {
            sb.append(alphabet.charAt(RANDOM.nextInt(alphabet.length())));
        }
        return sb.toString();
    }

    // ---- session requests ----

    @Transactional(readOnly = true)
    public List<Views.SessionRequestView> sessionRequests(String city, UUID me) {
        return jdbc.sql("""
                        SELECT r.id FROM session_requests r JOIN venues v ON v.id = r.venue_id
                        WHERE lower(v.city) = lower(:city) AND r.starts_at > :now
                        ORDER BY r.starts_at
                        """).param("city", city).param("now", Jdbc.ts(clock.instant()))
                .query(UUID.class).list().stream().map(id -> requestView(id, me)).toList();
    }

    @Transactional
    public Views.SessionRequestView createSessionRequest(UUID me, UUID venueId, Instant startsAt, Band band) {
        if (!startsAt.isAfter(clock.instant())) {
            throw ApiException.unprocessable("START_IN_PAST", "Pick a time in the future");
        }
        if (venues.get(venueId) == null) {
            throw ApiException.notFound("Venue", venueId);
        }
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO session_requests (id, venue_id, starts_at, band, created_by)
                        VALUES (:id, :v, :at, :band, :by)
                        """).param("id", id).param("v", venueId).param("at", Jdbc.ts(startsAt))
                .param("band", band.name()).param("by", me).update();
        jdbc.sql("INSERT INTO session_request_interest (request_id, player_id) VALUES (:r, :p)")
                .param("r", id).param("p", me).update();
        return requestView(id, me);
    }

    /** Joining the 4th committed player auto-creates the session and books everyone in (spec §4.2). */
    @Transactional
    public Views.SessionRequestView joinSessionRequest(UUID me, UUID requestId) {
        var row = jdbc.sql("SELECT * FROM session_requests WHERE id = :id FOR UPDATE").param("id", requestId)
                .query((rs, i) -> new Object[]{Jdbc.uuid(rs, "venue_id"), Jdbc.instant(rs, "starts_at"),
                        rs.getString("band"), Jdbc.uuid(rs, "created_by"), Jdbc.uuid(rs, "session_id")})
                .optional().orElseThrow(() -> ApiException.notFound("Session request", requestId));
        jdbc.sql("INSERT INTO session_request_interest (request_id, player_id) VALUES (:r, :p) ON CONFLICT DO NOTHING")
                .param("r", requestId).param("p", me).update();
        List<UUID> interested = jdbc.sql(
                        "SELECT player_id FROM session_request_interest WHERE request_id = :r ORDER BY created_at")
                .param("r", requestId).query(UUID.class).list();
        if (row[4] == null && interested.size() >= REQUEST_THRESHOLD) {
            UUID venueId = (UUID) row[0];
            Instant startsAt = (Instant) row[1];
            Band band = Band.valueOf((String) row[2]);
            VenueRepository.Venue venue = venues.get(venueId);
            double bandMin = Double.isInfinite(band.min()) ? 0 : band.min();
            double bandMax = Double.isInfinite(band.max()) ? 4000 : band.max();
            SessionRow session = new SessionRow(UUID.randomUUID(), "BADMINTON", venueId, "Court 1",
                    (UUID) row[3], venue.city(), startsAt, startsAt.plus(Duration.ofHours(2)), bandMin, bandMax,
                    SessionMode.LADDER, 6, 9, 1100, "GBP", 0, SessionStatus.OPEN, 0, null, null);
            sessions.insert(session);
            for (UUID pid : interested) {
                if (sessions.claimSeat(session.id())) {
                    jdbc.sql("""
                                    INSERT INTO bookings (id, session_id, player_id, state, idempotency_key,
                                                          amount_minor, hold_expires_at)
                                    VALUES (:id, :s, :p, 'PENDING_PAYMENT', :key, :amount, :hold)
                                    ON CONFLICT DO NOTHING
                                    """).param("id", UUID.randomUUID()).param("s", session.id()).param("p", pid)
                            .param("key", "request:" + requestId).param("amount", session.priceMinor())
                            .param("hold", Jdbc.ts(clock.instant().plus(Duration.ofMinutes(30)))).update();
                }
            }
            jdbc.sql("UPDATE session_requests SET session_id = :s WHERE id = :r")
                    .param("s", session.id()).param("r", requestId).update();
        }
        return requestView(requestId, me);
    }

    private Views.SessionRequestView requestView(UUID requestId, UUID me) {
        return jdbc.sql("""
                        SELECT r.id, r.venue_id, v.name AS venue_name, r.starts_at, r.band, r.session_id,
                               (SELECT count(*) FROM session_request_interest i WHERE i.request_id = r.id) AS interested,
                               EXISTS (SELECT 1 FROM session_request_interest i
                                       WHERE i.request_id = r.id AND i.player_id = :me) AS joined
                        FROM session_requests r JOIN venues v ON v.id = r.venue_id WHERE r.id = :id
                        """).param("id", requestId).param("me", me)
                .query((rs, i) -> new Views.SessionRequestView(Jdbc.uuid(rs, "id"), Jdbc.uuid(rs, "venue_id"),
                        rs.getString("venue_name"), Jdbc.instant(rs, "starts_at"), rs.getString("band"),
                        rs.getInt("interested"), REQUEST_THRESHOLD, rs.getBoolean("joined"),
                        Jdbc.uuid(rs, "session_id")))
                .single();
    }
}
