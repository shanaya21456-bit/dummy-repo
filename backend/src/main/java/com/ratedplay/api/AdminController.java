package com.ratedplay.api;

import com.ratedplay.common.Sport;
import com.ratedplay.rating.app.RatingReplayService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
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

    public AdminController(RatingReplayService replay) {
        this.replay = replay;
    }

    @PostMapping("/rating-replays")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void replay(@RequestParam(defaultValue = "BADMINTON") Sport sport,
                       @Valid @RequestBody Dtos.ReplayRequest body) {
        replay.start(sport.name(), body.targetVersion());
    }
}
