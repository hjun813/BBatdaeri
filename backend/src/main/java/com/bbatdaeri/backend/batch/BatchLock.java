package com.bbatdaeri.backend.batch;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.SQLException;

@Component
public class BatchLock {
    private static final Logger log = LoggerFactory.getLogger(BatchLock.class);
    private final JdbcTemplate jdbc;

    public BatchLock(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void run(String job, Runnable work) {
        jdbc.execute((ConnectionCallback<Void>) connection -> {
            String lock = "bbatdaeri:" + connection.getCatalog() + ":" + job;
            if (!call(connection, "SELECT GET_LOCK(?, 0)", lock)) {
                log.info("{} 수집은 다른 실행에서 진행 중입니다.", job);
                return null;
            }
            try {
                work.run();
            } finally {
                call(connection, "SELECT RELEASE_LOCK(?)", lock);
            }
            return null;
        });
    }

    private boolean call(Connection connection, String query, String name) throws SQLException {
        try (var statement = connection.prepareStatement(query)) {
            statement.setString(1, name);
            try (var result = statement.executeQuery()) {
                return result.next() && result.getInt(1) == 1;
            }
        }
    }
}
