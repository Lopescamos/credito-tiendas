package pe.edu.upc.center.creditotiendas.audit.infrastructure.persistence.jpa.adapters;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import pe.edu.upc.center.creditotiendas.audit.domain.model.aggregates.OperationLog;
import pe.edu.upc.center.creditotiendas.audit.domain.model.commands.RegisterOperationCommand;
import pe.edu.upc.center.creditotiendas.audit.domain.model.queries.GetOperationLogsQuery;
import pe.edu.upc.center.creditotiendas.audit.domain.model.valueobjects.OperationActions;
import pe.edu.upc.center.creditotiendas.shared.infrastructure.persistence.jpa.configuration.JpaAuditingConfiguration;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration test of the audit adapter against H2 via Flyway. Covers the dynamic
 * {@code Specification} (every combination of filters) and the DESC order on {@code occurredAt}.
 */
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({OperationLogRepositoryImpl.class, JpaAuditingConfiguration.class})
class OperationLogRepositoryImplTest {

    @Autowired
    private OperationLogRepositoryImpl repository;

    private final Instant t1 = Instant.parse("2026-01-01T10:00:00Z");
    private final Instant t2 = Instant.parse("2026-01-02T10:00:00Z");
    private final Instant t3 = Instant.parse("2026-01-03T10:00:00Z");

    @BeforeEach
    void seed() {
        repository.save(log(1L, OperationActions.CREATE, "Product", 10L, t1));
        repository.save(log(2L, OperationActions.UPDATE, "Product", 11L, t2));
        repository.save(log(1L, OperationActions.SIGN_IN, "User", null, t3));
    }

    @Test
    void returnsAllOrderedByOccurredAtDescendingWhenNoFilter() {
        var result = repository.search(new GetOperationLogsQuery(null, null, null, null, null));

        assertThat(result).hasSize(3);
        assertThat(result.stream().map(OperationLog::getOccurredAt)).containsExactly(t3, t2, t1);
    }

    @Test
    void filtersByUserId() {
        var result = repository.search(new GetOperationLogsQuery(1L, null, null, null, null));

        assertThat(result).hasSize(2);
        assertThat(result).allMatch(l -> l.getUserId() == 1L);
    }

    @Test
    void filtersByAction() {
        var result = repository.search(new GetOperationLogsQuery(null, OperationActions.CREATE, null, null, null));

        assertThat(result).singleElement().extracting(OperationLog::getAction).isEqualTo(OperationActions.CREATE);
    }

    @Test
    void filtersByEntityCaseInsensitive() {
        var result = repository.search(new GetOperationLogsQuery(null, null, "product", null, null));

        assertThat(result).hasSize(2).allMatch(l -> l.getEntity().equals("Product"));
    }

    @Test
    void ignoresBlankEntityFilter() {
        var result = repository.search(new GetOperationLogsQuery(null, null, "   ", null, null));

        assertThat(result).hasSize(3);
    }

    @Test
    void filtersByDateRangeInclusive() {
        var result = repository.search(new GetOperationLogsQuery(null, null, null, t2, t3));

        assertThat(result).hasSize(2);
        assertThat(result.stream().map(OperationLog::getOccurredAt)).containsExactly(t3, t2);
    }

    @Test
    void combinesEveryFilter() {
        var result = repository.search(new GetOperationLogsQuery(
                1L, OperationActions.SIGN_IN, "user", t2, t3));

        assertThat(result).singleElement()
                .satisfies(l -> {
                    assertThat(l.getUserId()).isEqualTo(1L);
                    assertThat(l.getAction()).isEqualTo(OperationActions.SIGN_IN);
                    assertThat(l.getEntity()).isEqualTo("User");
                });
    }

    @Test
    void savePopulatesAuditingFields() {
        var saved = repository.save(log(9L, OperationActions.DELETE, "Product", 99L, t1));

        assertThat(saved.getId()).isNotNull();
        var fetched = repository.search(new GetOperationLogsQuery(9L, null, null, null, null));
        assertThat(fetched).singleElement().extracting(OperationLog::getEntityId).isEqualTo(99L);
    }

    private OperationLog log(Long userId, OperationActions action, String entity, Long entityId, Instant occurredAt) {
        return new OperationLog(new RegisterOperationCommand(userId, action, entity, entityId,
                "detail", "127.0.0.1", occurredAt));
    }
}
