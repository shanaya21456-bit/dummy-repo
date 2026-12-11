package com.ratedplay.config;

import com.ratedplay.booking.CancellationPolicy;
import com.ratedplay.onboarding.LevelQuestionnaire;
import com.ratedplay.rating.engine.EligibilityPolicy;
import com.ratedplay.rating.engine.RatingParameters;
import com.ratedplay.rating.engine.SessionRatingCalculator;
import com.ratedplay.rating.engine.TeamRatingStrategy;
import com.ratedplay.schedule.ConstraintRotationScheduler;
import com.ratedplay.schedule.RotationScheduler;
import com.ratedplay.schedule.ScheduleWeights;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/** Wires the framework-free domain engines. They stay testable without Spring. */
@Configuration
public class DomainConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    RatingParameters ratingParameters(RatedPlayProperties props) {
        RatedPlayProperties.Rating r = props.rating();
        RatingParameters d = RatingParameters.defaults();
        return new RatingParameters(r.tau(), d.minDeviation(), d.maxDeviation(), d.defaultVolatility(),
                r.winWeight(), r.provisionalGames(), r.establishedGames(), r.establishedSessionCap(),
                d.idlePeriodDays(), r.rustyAfterDays(), d.rustyDeviationFloor());
    }

    @Bean
    SessionRatingCalculator sessionRatingCalculator(RatingParameters params, RatedPlayProperties props) {
        TeamRatingStrategy weighted = TeamRatingStrategy.weakerWeighted(props.rating().weakerPartnerWeight());
        // Active drives ratings; shadow is logged per game so the A/B in spec §3.3 can be evaluated offline.
        return props.rating().activeTeamStrategy() == RatedPlayProperties.TeamStrategy.AVERAGE
                ? new SessionRatingCalculator(params, TeamRatingStrategy.AVERAGE, weighted)
                : new SessionRatingCalculator(params, weighted, TeamRatingStrategy.AVERAGE);
    }

    @Bean
    RotationScheduler rotationScheduler(RatedPlayProperties props) {
        return new ConstraintRotationScheduler(ScheduleWeights.defaults(), props.schedule().restarts());
    }

    @Bean
    EligibilityPolicy eligibilityPolicy(RatedPlayProperties props) {
        return new EligibilityPolicy(props.rating().bandOverlap());
    }

    @Bean
    CancellationPolicy cancellationPolicy(RatedPlayProperties props) {
        return new CancellationPolicy(props.booking().fullRefundBefore(), props.booking().creditBefore());
    }

    @Bean
    LevelQuestionnaire levelQuestionnaire() {
        return new LevelQuestionnaire();
    }
}
