package pe.edu.upc.center.creditotiendas.iam.infrastructure.persistence.jpa.adapters;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import pe.edu.upc.center.creditotiendas.iam.domain.model.aggregates.Role;
import pe.edu.upc.center.creditotiendas.iam.domain.model.aggregates.User;
import pe.edu.upc.center.creditotiendas.iam.domain.model.valueobjects.EmailAddress;
import pe.edu.upc.center.creditotiendas.iam.domain.model.valueobjects.Roles;
import pe.edu.upc.center.creditotiendas.shared.infrastructure.persistence.jpa.configuration.JpaAuditingConfiguration;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.model.aggregates.Store;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.model.commands.CreateStoreCommand;
import pe.edu.upc.center.creditotiendas.storemanagement.infrastructure.persistence.jpa.adapters.StoreRepositoryImpl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Integration test of the IAM user adapter against H2 via Flyway. Covers the domain ↔
 * persistence round-trip (including store assignments), case-insensitive email uniqueness
 * and the guard that fails when the user's role has not been seeded.
 */
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
// Base H2 propia (en vez de la compartida "creditotiendas_test" de application-test.properties):
// los tests @SpringBootTest siembran datos reales (roles, admin inicial) en esa base compartida
// sin hacer rollback, y contaminaban a existsByRoleIsTrueOnlyForSeededRoles.
@TestPropertySource(properties = "spring.datasource.url=jdbc:h2:mem:user-repository-test")
@Import({UserRepositoryImpl.class, RoleRepositoryImpl.class, StoreRepositoryImpl.class, JpaAuditingConfiguration.class})
class UserRepositoryImplTest {

    @Autowired private UserRepositoryImpl userRepository;
    @Autowired private RoleRepositoryImpl roleRepository;
    @Autowired private StoreRepositoryImpl storeRepository;

    @BeforeEach
    void seedRoles() {
        for (var role : Roles.values()) {
            if (!roleRepository.existsByName(role)) {
                roleRepository.save(new Role(role));
            }
        }
    }

    @Test
    void savePersistsUserAndReturnsItWithId() {
        var saved = userRepository.save(buildUser("ana@test.local", Roles.STORE_ADMIN));

        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getEmail().value()).isEqualTo("ana@test.local");
        assertThat(saved.getRole()).isEqualTo(Roles.STORE_ADMIN);
    }

    @Test
    void findByEmailNormalizesCase() {
        userRepository.save(buildUser("ana@test.local", Roles.CLIENT));

        assertThat(userRepository.findByEmail(new EmailAddress("Ana@Test.Local"))).isPresent();
        assertThat(userRepository.existsByEmail(new EmailAddress("ANA@TEST.LOCAL"))).isTrue();
    }

    @Test
    void findByIdReturnsEmptyWhenMissing() {
        assertThat(userRepository.findById(999L)).isEmpty();
    }

    @Test
    void existsByRoleIsTrueOnlyForSeededRoles() {
        userRepository.save(buildUser("pedro@test.local", Roles.STORE_ADMIN));

        assertThat(userRepository.existsByRole(Roles.STORE_ADMIN)).isTrue();
        assertThat(userRepository.existsByRole(Roles.SYSTEM_ADMIN)).isFalse();
    }

    @Test
    void storeAssignmentsAreRoundTrippedByTheAssembler() {
        var storeA = storeRepository.save(buildStore("20601234567")).getId();
        var storeB = storeRepository.save(buildStore("20111111111")).getId();
        var user = buildUser("pedro@test.local", Roles.STORE_ADMIN);
        user.assignToStore(storeA);
        user.assignToStore(storeB);
        var savedId = userRepository.save(user).getId();

        var reloaded = userRepository.findById(savedId).orElseThrow();
        assertThat(reloaded.getActiveStoreIds()).containsExactlyInAnyOrder(storeA, storeB);
    }

    @Test
    void savingAUserWithoutASeededRoleFails() {
        roleRepository.getClass(); // keep the role repo bean referenced for clarity
        var orphan = new User(new EmailAddress("orphan@test.local"), "No", "Role", "hashed", null);

        assertThatThrownBy(() -> userRepository.save(orphan))
                .isInstanceOf(Exception.class);
    }

    private User buildUser(String email, Roles role) {
        return new User(new EmailAddress(email), "First", "Last", "hashed", role);
    }

    private Store buildStore(String ruc) {
        return new Store(new CreateStoreCommand(ruc, "Bodega Don Lucho S.A.C.",
                "Bodega Don Lucho", "Av. Los Olivos 123", "987654321"));
    }
}
