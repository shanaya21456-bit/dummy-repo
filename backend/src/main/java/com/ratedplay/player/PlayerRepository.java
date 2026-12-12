package com.ratedplay.player;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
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

    /** Display names for a set of players (rotation screen, rosters). Missing names fall back to "Player". */
    public Map<UUID, String> names(Collection<UUID> ids) {
        Map<UUID, String> out = new LinkedHashMap<>();
        if (ids.isEmpty()) {
            return out;
        }
        jdbc.sql("SELECT id, display_name FROM players WHERE id IN (:ids)").param("ids", ids)
                .query((rs, i) -> out.put(com.ratedplay.common.Jdbc.uuid(rs, "id"),
                        rs.getString("display_name") == null ? "Player" : rs.getString("display_name")))
                .list();
        ids.forEach(id -> out.putIfAbsent(id, "Player"));
        return out;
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
