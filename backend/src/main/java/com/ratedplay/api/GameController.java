package com.ratedplay.api;

import com.ratedplay.common.CurrentUser;
import com.ratedplay.game.GameRow;
import com.ratedplay.game.ScoreService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/v1/games")
public class GameController {

    private final ScoreService scores;

    public GameController(ScoreService scores) {
        this.scores = scores;
    }

    /** PUT: idempotent on {@code submissionId}, so the offline queue can be replayed safely. */
    @PutMapping("/{gameId}/score")
    public GameRow submit(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID gameId,
                          @Valid @RequestBody Dtos.ScoreRequest body) {
        return scores.submit(gameId, CurrentUser.id(jwt), body.scoreA(), body.scoreB(), body.submissionId());
    }

    @PostMapping("/{gameId}/confirmation")
    public GameRow confirm(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID gameId) {
        return scores.confirm(gameId, CurrentUser.id(jwt));
    }

    @PostMapping("/{gameId}/dispute")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void dispute(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID gameId) {
        scores.dispute(gameId, CurrentUser.id(jwt));
    }

    @PutMapping("/{gameId}/resolution")
    public GameRow resolve(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID gameId,
                           @Valid @RequestBody Dtos.ResolveRequest body) {
        return scores.resolve(gameId, CurrentUser.id(jwt), body.scoreA(), body.scoreB());
    }
}
