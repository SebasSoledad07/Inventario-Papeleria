package com.soledad.inventariopapeleria.integracion;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Provee PostgreSQL 16 aislado durante la vida del contexto de Spring. */
@TestConfiguration(proxyBeanMethods = false)
class PostgresPruebas {

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        return new PostgreSQLContainer("postgres:16");
    }
}
