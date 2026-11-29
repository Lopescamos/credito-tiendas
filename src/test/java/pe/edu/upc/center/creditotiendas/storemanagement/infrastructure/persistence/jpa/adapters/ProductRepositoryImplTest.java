package pe.edu.upc.center.creditotiendas.storemanagement.infrastructure.persistence.jpa.adapters;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import pe.edu.upc.center.creditotiendas.shared.infrastructure.persistence.jpa.configuration.JpaAuditingConfiguration;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.model.aggregates.Product;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.model.aggregates.Store;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.model.commands.CreateProductCommand;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.model.commands.CreateStoreCommand;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.model.valueobjects.ProductTypes;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration test of the {@link Product} adapter against H2 via Flyway. Covers the two
 * store-scoped queries (every product vs. active only) and that both come back ordered by name.
 */
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({ProductRepositoryImpl.class, StoreRepositoryImpl.class, JpaAuditingConfiguration.class})
class ProductRepositoryImplTest {

    @Autowired private ProductRepositoryImpl repository;
    @Autowired private StoreRepositoryImpl storeRepository;

    @Test
    void savePersistsAProductAndReturnsItWithId() {
        var storeId = persistStore("20601234567");
        var saved = repository.save(new Product(command(storeId, "Arroz")));

        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getStoreId()).isEqualTo(storeId);
        assertThat(saved.isActive()).isTrue();
    }

    @Test
    void findAllByStoreIdReturnsProductsOrderedByName() {
        var storeId = persistStore("20601234567");
        repository.save(new Product(command(storeId, "Zumo")));
        repository.save(new Product(command(storeId, "Arroz")));
        repository.save(new Product(command(storeId, "Mantequilla")));

        var result = repository.findAllByStoreId(storeId);

        assertThat(result).extracting(Product::getName)
                .containsExactly("Arroz", "Mantequilla", "Zumo");
    }

    @Test
    void findAllActiveByStoreIdHidesDeactivatedProducts() {
        var storeId = persistStore("20601234567");
        var active = repository.save(new Product(command(storeId, "Arroz")));
        var hidden = repository.save(new Product(command(storeId, "Avena")));
        hidden.deactivate();
        repository.save(hidden);

        var result = repository.findAllActiveByStoreId(storeId);

        assertThat(result).extracting(Product::getId).containsExactly(active.getId());
    }

    @Test
    void findAllByStoreIdIsScopedToTheStore() {
        var storeA = persistStore("20601234567");
        var storeB = persistStore("20111111111");
        repository.save(new Product(command(storeA, "Arroz")));
        repository.save(new Product(command(storeB, "Arroz")));

        assertThat(repository.findAllByStoreId(storeA)).hasSize(1);
        assertThat(repository.findAllByStoreId(storeB)).hasSize(1);
    }

    private Long persistStore(String ruc) {
        return storeRepository.save(new Store(new CreateStoreCommand(ruc, "Bodega Don Lucho S.A.C.",
                "Bodega Don Lucho", "Av. Los Olivos 123", "987654321"))).getId();
    }

    private static CreateProductCommand command(Long storeId, String name) {
        return new CreateProductCommand(storeId, name, "desc", ProductTypes.PRODUCT,
                "Distribuidora", "Marca", null, new BigDecimal("10.00"), new BigDecimal("11.00"));
    }
}
