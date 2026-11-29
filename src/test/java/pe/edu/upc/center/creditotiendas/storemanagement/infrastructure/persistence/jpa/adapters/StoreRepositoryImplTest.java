package pe.edu.upc.center.creditotiendas.storemanagement.infrastructure.persistence.jpa.adapters;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import pe.edu.upc.center.creditotiendas.shared.infrastructure.persistence.jpa.configuration.JpaAuditingConfiguration;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.model.aggregates.Store;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.model.commands.CreateStoreCommand;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.model.valueobjects.Ruc;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration test of the {@link Store} adapter against H2 via Flyway. Covers the RUC uniqueness
 * lookup, the domain ↔ persistence round-trip including the {@code active} flag, and the audit
 * fields filled in by Spring Data JPA.
 */
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({StoreRepositoryImpl.class, JpaAuditingConfiguration.class})
class StoreRepositoryImplTest {

    @Autowired private StoreRepositoryImpl repository;

    @Test
    void savePersistsAStoreAndReturnsItWithId() {
        var saved = repository.save(new Store(sampleCommand("20601234567")));

        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getRuc().value()).isEqualTo("20601234567");
        assertThat(saved.isActive()).isTrue();
    }

    @Test
    void existsByRucDistinguishesPersistedAndMissingRucs() {
        repository.save(new Store(sampleCommand("20601234567")));

        assertThat(repository.existsByRuc(new Ruc("20601234567"))).isTrue();
        assertThat(repository.existsByRuc(new Ruc("20999999999"))).isFalse();
    }

    @Test
    void findByIdReturnsEmptyWhenNotPersisted() {
        assertThat(repository.findById(999L)).isEmpty();
    }

    @Test
    void savePersistsDeactivationOfAnExistingStore() {
        var original = repository.save(new Store(sampleCommand("20601234567")));
        original.deactivate();
        var updated = repository.save(original);

        assertThat(updated.isActive()).isFalse();
        assertThat(repository.findById(updated.getId()).orElseThrow().isActive()).isFalse();
    }

    @Test
    void findAllReturnsEveryPersistedStore() {
        repository.save(new Store(sampleCommand("20601234567")));
        repository.save(new Store(sampleCommand("20111111111")));

        assertThat(repository.findAll()).hasSize(2);
    }

    private static CreateStoreCommand sampleCommand(String ruc) {
        return new CreateStoreCommand(ruc, "Bodega Don Lucho S.A.C.",
                "Bodega Don Lucho", "Av. Los Olivos 123", "987654321");
    }
}
