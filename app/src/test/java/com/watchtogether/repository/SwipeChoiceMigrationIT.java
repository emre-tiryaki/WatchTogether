package com.watchtogether.repository;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.assertj.core.api.Assertions.assertThat;

/** Votes from before the detailed choices must survive the upgrade. */
class SwipeChoiceMigrationIT {

    @Test
    void oldVotesBecomeChoices() {
        var database = new DriverManagerDataSource("jdbc:h2:mem:swipe-choice;DB_CLOSE_DELAY=-1", "sa", "");
        JdbcTemplate jdbc = new JdbcTemplate(database);
        Flyway.configure().dataSource(database).target("1").load().migrate();
        jdbc.update("insert into users (username, username_key, password_hash, created_at) values ('a', 'a', 'h', now())");
        jdbc.update("insert into rooms (code, host_id, status, created_at) values ('ABCDEF', 1, 'SWIPING', now())");
        jdbc.update("insert into swipes (room_id, user_id, movie_id, liked, created_at) "
                + "values (1, 1, 1, true, now()), (1, 1, 2, false, now())");

        Flyway.configure().dataSource(database).load().migrate();

        assertThat(jdbc.queryForList("select choice from swipes order by movie_id", String.class))
                .containsExactly("WANT", "NO");
    }
}
