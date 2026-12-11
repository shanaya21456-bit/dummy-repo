package com.ratedplay.player;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public class PlayerRepository {

    private final JdbcClient jdbc;

    public PlayerRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public boolean exists(UUID id) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM players WHERE id = :id)").param("id", id)
                .query(Boolean.class).single();
    }

    public boolean isVerifiedHost(UUID id) {
        return jdbc.sql("SELECT COALESCE((SELECT verified_host FROM players WHERE id = :id), false)")
                .param("id", id).query(Boolean.class).single();
    }

    /** Created on first onboarding; profile data beyond this lives in the user/profile service. */
    public void upsert(UUID id, String displayName, String city) {
        jdbc.sql("""
                        INSERT INTO players (id, display_name, city) VALUES (:id, :name, :city)
                        ON CONFLICT (id) DO UPDATE SET display_name = EXCLUDED.display_name, city = EXCLUDED.city
                        """)
                .param("id", id).param("name", displayName).param("city", city).update();
    }
}
