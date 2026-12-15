package com.aiinterview.platform.rubric;

import com.aiinterview.platform.model.enums.QuestionArchetype;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.test.context.TestPropertySource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import static org.assertj.core.api.Assertions.*;

@DataJpaTest(properties = {"spring.flyway.enabled=false", "spring.jpa.hibernate.ddl-auto=create-drop", "spring.datasource.url=jdbc:h2:mem:rubric_persistence;MODE=MySQL;DB_CLOSE_DELAY=-1"})
@TestPropertySource(properties = "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect")
@EntityScan(basePackages = {"com.aiinterview.platform.model.entity", "com.aiinterview.platform.rubric"})
@Import({RubricService.class, RubricPersistenceTest.Config.class})
class RubricPersistenceTest {
    @TestConfiguration static class Config {
        @Bean ObjectMapper rubricMapper() { return new ObjectMapper().findAndRegisterModules(); }
    }
    @Autowired RubricService service;
    @Autowired RubricRevisionRepository repository;
    @Test void persistsAllSixArchetypesAndPreservesPriorRevision() {
        for (QuestionArchetype a : QuestionArchetype.values()) {
            var first = service.update(a, RubricServiceTest.request(0));
            var second = service.update(a, RubricServiceTest.request(1));
            assertThat(first.revision()).isEqualTo(1);
            assertThat(second.revision()).isEqualTo(2);
            assertThat(service.latest(a)).isEqualTo(second);
        }
        assertThat(repository.count()).isEqualTo(12);
        assertThat(repository.findAll()).filteredOn(r -> r.getSnapshot().contains("\"revision\":1")).hasSize(6);
    }
    @Test void migrationSeedsSixValidScorableDefinitionsAndEnforcesUniqueRevisions() throws Exception {
        try (var connection = java.sql.DriverManager.getConnection("jdbc:h2:mem:rubric_seed;MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "")) {
            var populator = new org.springframework.jdbc.datasource.init.ResourceDatabasePopulator();
            populator.setSqlScriptEncoding("UTF-8");
            populator.addScript(new org.springframework.core.io.ClassPathResource("db/migration/V2026121301__rubric_revisions.sql"));
            populator.populate(connection);
            var mapper = new ObjectMapper().findAndRegisterModules();
            try (var statement = connection.createStatement(); var rows = statement.executeQuery("SELECT snapshot FROM rubric_revision")) {
                int count = 0;
                while (rows.next()) {
                    var d = mapper.readValue(rows.getString(1), RubricDefinition.class);
                    var scores = new java.util.HashMap<String, Double>();
                    d.criteria().forEach(c -> scores.put(c.id(), 4.0));
                    assertThat(service.calculate(d, scores).score()).isEqualByComparingTo("10.0");
                    assertThat(d.revision()).isEqualTo(1);
                    count++;
                }
                assertThat(count).isEqualTo(6);
            }
            try (var statement = connection.createStatement()) {
                assertThatThrownBy(() -> statement.executeUpdate("INSERT INTO rubric_revision(archetype, revision, snapshot) VALUES ('DEFINITION', 1, '{}')"))
                        .isInstanceOf(java.sql.SQLException.class);
            }
        }
    }}
