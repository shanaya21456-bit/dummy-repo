package com.ratedplay.api;

import com.ratedplay.common.CurrentUser;
import com.ratedplay.growth.GrowthDomain;
import com.ratedplay.growth.GrowthService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Roadmap Phases 2-4 endpoints: seasons, leaderboards, badges, friends/chat, wallet, leagues, venues, coaching, verification. */
@RestController
@RequestMapping("/v1")
public class GrowthController {

    private final GrowthService growth;

    @Value("${ratedplay.auth.jwt-secret:}")
    private String jwtSecret;

    public GrowthController(GrowthService growth) {
        this.growth = growth;
    }

    private String signingKey() {
        return jwtSecret == null || jwtSecret.isBlank() ? "dev-verification-key" : jwtSecret;
    }

    // Phase 2
    @GetMapping("/seasons/current")
    public GrowthService.SeasonView currentSeason() {
        return growth.currentSeason();
    }

    @GetMapping("/players/me/season-rating")
    public Map<String, Object> seasonRating(@AuthenticationPrincipal Jwt jwt) {
        return Map.of("seasonEndRating", growth.seasonEndRating(CurrentUser.id(jwt)));
    }

    @GetMapping("/leaderboards")
    public List<GrowthService.LeaderboardEntry> leaderboard(@RequestParam(required = false) String city,
                                                            @RequestParam(defaultValue = "1200") int bandMin,
                                                            @RequestParam(required = false) String venueId,
                                                            @RequestParam(required = false) String clubId) {
        return growth.leaderboard(city, bandMin, venueId, clubId);
    }

    @GetMapping("/players/me/badges")
    public List<String> badges(@AuthenticationPrincipal Jwt jwt) {
        return growth.badges(CurrentUser.id(jwt));
    }

    @GetMapping("/players/me/streak")
    public Map<String, Object> streak(@AuthenticationPrincipal Jwt jwt) {
        return Map.of("weeks", growth.streakWeeks(CurrentUser.id(jwt)));
    }

    public record TeammateRatingRequest(int punctuality, int sportsmanship, int levelAccuracy) {
    }

    @PostMapping("/sessions/{sessionId}/teammate-ratings/{ratedId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void rateTeammate(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID sessionId,
                             @PathVariable UUID ratedId, @Valid @RequestBody TeammateRatingRequest body) {
        growth.rateTeammate(sessionId, CurrentUser.id(jwt), ratedId, body.punctuality(), body.sportsmanship(),
                body.levelAccuracy());
    }

    @GetMapping("/players/{playerId}/teammate-summary")
    public GrowthService.TeammateRatingSummary teammateSummary(@PathVariable UUID playerId) {
        return growth.teammateSummary(playerId);
    }

    @GetMapping("/players/{playerId}/sandbagging")
    public GrowthService.SandbaggingView sandbagging(@PathVariable UUID playerId) {
        return growth.sandbagging(playerId);
    }

    @PostMapping("/players/me/friends/{friendId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void addFriend(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID friendId) {
        growth.addFriend(CurrentUser.id(jwt), friendId);
    }

    @GetMapping("/players/me/friends")
    public List<UUID> friends(@AuthenticationPrincipal Jwt jwt) {
        return growth.friends(CurrentUser.id(jwt));
    }

    @GetMapping("/players/me/played-with")
    public List<UUID> playedWith(@AuthenticationPrincipal Jwt jwt) {
        return growth.playedWith(CurrentUser.id(jwt));
    }

    public record MessageRequest(String body) {
    }

    @PostMapping("/sessions/{sessionId}/messages")
    public Map<String, Object> postMessage(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID sessionId,
                                           @Valid @RequestBody MessageRequest body) {
        return Map.of("id", growth.postMessage(sessionId, CurrentUser.id(jwt), body.body()));
    }

    @GetMapping("/sessions/{sessionId}/messages")
    public List<Map<String, Object>> messages(@PathVariable UUID sessionId) {
        return growth.messages(sessionId);
    }

    @GetMapping("/players/me/referral-code")
    public Map<String, Object> referralCode(@AuthenticationPrincipal Jwt jwt) {
        return Map.of("code", growth.referralCode(CurrentUser.id(jwt)));
    }

    public record ReferralRequest(String code) {
    }

    @PostMapping("/players/me/referral")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void applyReferral(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ReferralRequest body) {
        growth.applyReferral(CurrentUser.id(jwt), body.code());
    }

    // Phase 3
    @GetMapping("/players/me/wallet")
    public Map<String, Object> wallet(@AuthenticationPrincipal Jwt jwt) {
        return Map.of("balanceMinor", growth.walletBalance(CurrentUser.id(jwt)));
    }

    public record PackRequest(int singleSeatPriceMinor) {
    }

    @PostMapping("/players/me/packs")
    public Map<String, Object> buyPack(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody PackRequest body) {
        return Map.of("id", growth.buyPack(CurrentUser.id(jwt), body.singleSeatPriceMinor()));
    }

    @PostMapping("/players/me/packs/consume")
    public Map<String, Object> consumePack(@AuthenticationPrincipal Jwt jwt) {
        return Map.of("consumed", growth.consumePackCredit(CurrentUser.id(jwt)));
    }

    @GetMapping("/players/me/premium")
    public GrowthService.PremiumView premium(@AuthenticationPrincipal Jwt jwt) {
        return growth.premium(CurrentUser.id(jwt));
    }

    @PostMapping("/players/me/premium")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void subscribePremium(@AuthenticationPrincipal Jwt jwt) {
        growth.subscribePremium(CurrentUser.id(jwt));
    }

    public record LeagueRequest(String name, String city, String band, Instant startsAt) {
    }

    @PostMapping("/leagues")
    public Map<String, Object> createLeague(@Valid @RequestBody LeagueRequest body) {
        return Map.of("id", growth.createLeague(body.name(), body.city(), body.band(), body.startsAt()));
    }

    @GetMapping("/leagues/{leagueId}/standings")
    public List<GrowthDomain.LeagueEntry> leagueStandings(@PathVariable UUID leagueId) {
        return growth.leagueStandings(leagueId);
    }

    public record ConnectRequest(String stripeAccountId, int revenueShareBasisPoints) {
    }

    @PostMapping("/players/me/connect-account")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void linkConnect(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ConnectRequest body) {
        growth.linkConnectAccount(CurrentUser.id(jwt), body.stripeAccountId(), body.revenueShareBasisPoints());
    }

    @GetMapping("/players/me/payout")
    public Map<String, Object> payout(@AuthenticationPrincipal Jwt jwt,
                                      @RequestParam long sessionRevenueMinor) {
        return Map.of("payoutMinor", growth.hostPayout(CurrentUser.id(jwt), sessionRevenueMinor));
    }

    @PostMapping("/players/me/verified-host")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void verifiedHost(@AuthenticationPrincipal Jwt jwt) {
        growth.enrollVerifiedHost(CurrentUser.id(jwt));
    }

    // Phase 4
    @GetMapping("/venues/{venueId}/dashboard")
    public GrowthService.VenueDashboard venueDashboard(@PathVariable UUID venueId,
                                                       @RequestParam Instant from, @RequestParam Instant to) {
        return growth.venueDashboard(venueId, from, to);
    }

    public record CourtBlockRequest(Instant startsAt, Instant endsAt, String reason) {
    }

    @PostMapping("/courts/{courtId}/blocks")
    public Map<String, Object> blockCourt(@PathVariable UUID courtId, @Valid @RequestBody CourtBlockRequest body) {
        return Map.of("id", growth.blockCourt(courtId, body.startsAt(), body.endsAt(), body.reason()));
    }

    public record CoachRequest(String bio, int priceMinor) {
    }

    @PostMapping("/players/me/coach-profile")
    public Map<String, Object> createCoach(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CoachRequest body) {
        return Map.of("id", growth.createCoach(CurrentUser.id(jwt), body.bio(), body.priceMinor()));
    }

    @GetMapping("/coaches")
    public List<Map<String, Object>> coaches() {
        return growth.coaches();
    }

    public record CoachingBookingRequest(Instant startsAt) {
    }

    @PostMapping("/coaches/{coachId}/bookings")
    public Map<String, Object> bookCoaching(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID coachId,
                                            @Valid @RequestBody CoachingBookingRequest body) {
        return Map.of("id", growth.bookCoaching(coachId, CurrentUser.id(jwt), body.startsAt()));
    }

    public record PackageRequest(String kind, String name, String orgName, int seats, int priceMinor) {
    }

    @PostMapping("/packages")
    public Map<String, Object> createPackage(@Valid @RequestBody PackageRequest body) {
        return Map.of("id", growth.createPackage(body.kind(), body.name(), body.orgName(), body.seats(),
                body.priceMinor()));
    }

    @GetMapping("/rating-verifications/{playerId}")
    public GrowthService.VerificationView verifyRating(@PathVariable UUID playerId) {
        return growth.verifyRating(playerId, signingKey());
    }

    @GetMapping("/rating-verifications/check/{token}")
    public Map<String, Object> checkVerification(@PathVariable String token) {
        return Map.of("valid", growth.checkVerification(token));
    }
}
