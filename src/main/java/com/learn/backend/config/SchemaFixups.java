package com.learn.backend.config;

import com.learn.backend.enums.BattleStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Schema changes that ddl-auto=update can't make. Runs before other startup tasks.
 *
 * Hibernate 6 creates a CHECK constraint listing the enum values for battles.status, and ddl-auto=update never
 * changes it, so adding CANCELLED would make every cancel fail. This replaces that constraint whenever it doesn't
 * list every current BattleStatus value. Idempotent; PostgreSQL only.
 */
@Component
@Order(0)
public class SchemaFixups implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SchemaFixups.class);

    private final JdbcTemplate jdbc;

    public SchemaFixups(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void run(ApplicationArguments args) {
        String product = jdbc.execute((java.sql.Connection c) -> c.getMetaData().getDatabaseProductName());
        if (product == null || !product.toLowerCase().contains("postgres")) {
            return;
        }
        List<String[]> checks = jdbc.query(
                "select conname, pg_get_constraintdef(oid) from pg_constraint "
                        + "where conrelid = 'battles'::regclass and contype = 'c' "
                        + "and pg_get_constraintdef(oid) like '%status%'",
                (rs, i) -> new String[]{rs.getString(1), rs.getString(2)});
        boolean upToDate = !checks.isEmpty() && checks.stream().allMatch(c ->
                Arrays.stream(BattleStatus.values()).allMatch(s -> c[1].contains("'" + s.name() + "'")));
        if (upToDate) {
            return;
        }
        for (String[] c : checks) {
            jdbc.execute("alter table battles drop constraint \"" + c[0].replace("\"", "") + "\"");
        }
        String values = Arrays.stream(BattleStatus.values())
                .map(s -> "'" + s.name() + "'").collect(Collectors.joining(", "));
        jdbc.execute("alter table battles add constraint battles_status_check check (status in (" + values + "))");
        log.info("Updated battles_status_check to allow: {}", values);
    }
}
