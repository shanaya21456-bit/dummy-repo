package com.ratedplay.api;

import com.ratedplay.common.Sport;
import com.ratedplay.platform.AdminService;
import com.ratedplay.rating.app.RatingReplayService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Requires the {@code admin} scope (SecurityConfig). */
@RestController
@RequestMapping("/v1/admin")
public class AdminController {

    private final RatingReplayService replay;
    private final AdminService admin;

    public AdminController(RatingReplayService replay, AdminService admin) {
        this.replay = replay;
        this.admin = admin;
    }

    @GetMapping("/overview")
    public AdminService.Overview overview() {
        return admin.overview();
    }

    @GetMapping("/disputes")
    public java.util.List<AdminService.Dispute> disputes() {
        return admin.disputeQueue();
    }

    public record ResolveDisputeRequest(Integer scoreA, Integer scoreB) {
    }

    /** Corrected score, or null scores to void the game. Rolls back and re-applies ratings if needed. */
    @PutMapping("/disputes/{gameId}/resolution")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resolveDispute(@PathVariable java.util.UUID gameId, @RequestBody ResolveDisputeRequest body) {
        admin.resolveDispute(gameId, body.scoreA(), body.scoreB());
    }

    @PostMapping("/sessions/{sessionId}/rating-rollback")
    public java.util.Map<String, Integer> rollback(@PathVariable java.util.UUID sessionId,
                                                   @RequestParam(defaultValue = "BADMINTON") Sport sport) {
        return java.util.Map.of("playersRolledBack", admin.rollbackSessionRatings(sessionId, sport.name()));
    }

    @PostMapping("/rating-replays")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void replay(@RequestParam(defaultValue = "BADMINTON") Sport sport,
                       @Valid @RequestBody Dtos.ReplayRequest body) {
        replay.start(sport.name(), body.targetVersion());
    }
}
