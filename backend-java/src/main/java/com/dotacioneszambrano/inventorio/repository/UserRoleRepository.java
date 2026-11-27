package com.dotacioneszambrano.inventorio.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public class UserRoleRepository {

    private final JdbcTemplate jdbcTemplate;

    public UserRoleRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<Integer> findActiveRoleIds(Long userId) {
        return jdbcTemplate.query(
                """
                SELECT DISTINCT r.idrole
                FROM `userbyrole` ubr
                JOIN `role` r ON r.idrole = ubr.idrole
                WHERE ubr.iduser = ?
                  AND ubr.idEstado = 1
                  AND r.idEstado = 1
                ORDER BY r.idrole
                """,
                (resultSet, rowNumber) -> resultSet.getInt("idrole"),
                userId);
    }
}
