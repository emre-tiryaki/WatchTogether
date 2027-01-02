package com.watchtogether.repository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** The default database when no DATABASE_* variable is set. */
class H2PersistenceIT extends PersistenceContract {

    @Test
    void usesH2ByDefault(@Autowired JdbcTemplate jdbc) {
        assertThat(jdbc.queryForObject("select h2version()", String.class)).isNotBlank();
    }
}
