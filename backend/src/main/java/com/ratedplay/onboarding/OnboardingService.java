package com.ratedplay.onboarding;

import com.ratedplay.common.ApiException;
import com.ratedplay.config.RatedPlayProperties;
import com.ratedplay.player.PlayerRepository;
import com.ratedplay.rating.app.RatingQueryService;
import com.ratedplay.rating.app.RatingRepository;
import com.ratedplay.rating.app.RatingView;
import com.ratedplay.rating.engine.RatingParameters;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Questionnaire → seed rating with high deviation (spec §3.8). A seed is written once and never changed. */
@Service
public class OnboardingService {

    private final PlayerRepository players;
    private final RatingRepository ratings;
    private final RatingQueryService query;
    private final LevelQuestionnaire questionnaire;
    private final RatingParameters params;
    private final RatedPlayProperties props;
    private final JdbcClient jdbc;

    public OnboardingService(PlayerRepository players, RatingRepository ratings, RatingQueryService query,
                             LevelQuestionnaire questionnaire, RatingParameters params, RatedPlayProperties props,
                             JdbcClient jdbc) {
        this.players = players;
        this.ratings = ratings;
        this.query = query;
        this.questionnaire = questionnaire;
        this.params = params;
        this.props = props;
        this.jdbc = jdbc;
    }

    @Transactional
    public RatingView onboard(UUID playerId, String displayName, String city, String sport,
                              LevelQuestionnaire.Answers answers) {
        players.upsert(playerId, displayName, city);
        LevelQuestionnaire.Seed seed = questionnaire.seed(answers);
        int inserted = jdbc.sql("""
                        INSERT INTO player_rating_seeds (player_id, sport, rating, deviation)
                        VALUES (:p, :sport, :r, :rd) ON CONFLICT DO NOTHING
                        """)
                .param("p", playerId).param("sport", sport).param("r", seed.rating()).param("rd", seed.deviation())
                .update();
        if (inserted == 0) {
            throw ApiException.conflict("ALREADY_ONBOARDED", "Level questionnaire was already completed for " + sport);
        }
        ratings.insertIfAbsent(playerId, sport, props.rating().algorithmVersion(), seed.rating(), seed.deviation(),
                params.defaultVolatility());
        return query.toPublicView(playerId, sport);
    }
}
