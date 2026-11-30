package pe.edu.upc.center.creditotiendas.shared.application.internal.eventhandlers;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import pe.edu.upc.center.creditotiendas.creditmanagement.application.commandservices.CreditProfileCommandService;
import pe.edu.upc.center.creditotiendas.creditmanagement.domain.model.commands.CreateCreditProfileCommand;
import pe.edu.upc.center.creditotiendas.creditmanagement.domain.model.valueobjects.InterestRate;
import pe.edu.upc.center.creditotiendas.creditmanagement.domain.model.valueobjects.LateInterestRate;
import pe.edu.upc.center.creditotiendas.creditmanagement.domain.model.valueobjects.RateTypes;
import pe.edu.upc.center.creditotiendas.iam.application.commandservices.UserCommandService;
import pe.edu.upc.center.creditotiendas.iam.domain.model.commands.AssignUserToStoreCommand;
import pe.edu.upc.center.creditotiendas.iam.domain.model.commands.CreateUserCommand;
import pe.edu.upc.center.creditotiendas.iam.domain.model.valueobjects.Roles;
import pe.edu.upc.center.creditotiendas.storemanagement.application.commandservices.ProductCommandService;
import pe.edu.upc.center.creditotiendas.storemanagement.application.commandservices.StoreCommandService;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.model.commands.CreateProductCommand;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.model.commands.CreateStoreCommand;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.model.valueobjects.ProductTypes;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.repositories.CurrencyRepository;
import pe.edu.upc.center.creditotiendas.shared.application.result.Result;

import java.math.BigDecimal;

/**
 * Seeds a demo store with a store admin, a client and an active credit profile, so a developer
 * who just brought up the local Docker Postgres has data to test against without creating a
 * "casa raíz" by hand first.
 *
 * <p>Gated by {@code DEMO_SEED_ENABLED} (never set on Render), never the active profile, so this
 * can never run against a real deployment. On every startup where it is enabled, it wipes all
 * business data (stores, users other than the system admin, products, credit profiles, sales,
 * billing and audit rows) and recreates the demo data fresh, so the login below always works.</p>
 *
 * <p>Runs after {@code iamApplicationReadyEventHandler} and {@code storeManagementApplicationReadyEventHandler}
 * (roles and currencies must exist first).</p>
 */
@Slf4j
@Service("demoDataApplicationReadyEventHandler")
@Order(3)
public class DemoDataApplicationReadyEventHandler {

    private static final String DEMO_RUC = "20999999999";
    private static final String DEMO_STORE_ADMIN_EMAIL = "admin.demo@creditotiendas.pe";
    private static final String DEMO_CLIENT_EMAIL = "cliente.demo@creditotiendas.pe";
    private static final String DEMO_PASSWORD = "Demo1234";
    private static final String DEMO_CURRENCY_CODE = "PEN";

    private final JdbcTemplate jdbcTemplate;
    private final StoreCommandService storeCommandService;
    private final UserCommandService userCommandService;
    private final CreditProfileCommandService creditProfileCommandService;
    private final ProductCommandService productCommandService;
    private final CurrencyRepository currencyRepository;
    private final boolean demoSeedEnabled;

    public DemoDataApplicationReadyEventHandler(JdbcTemplate jdbcTemplate,
                                                 StoreCommandService storeCommandService,
                                                 UserCommandService userCommandService,
                                                 CreditProfileCommandService creditProfileCommandService,
                                                 ProductCommandService productCommandService,
                                                 CurrencyRepository currencyRepository,
                                                 @Value("${app.seed.demo-data.enabled:false}") boolean demoSeedEnabled) {
        this.jdbcTemplate = jdbcTemplate;
        this.storeCommandService = storeCommandService;
        this.userCommandService = userCommandService;
        this.creditProfileCommandService = creditProfileCommandService;
        this.productCommandService = productCommandService;
        this.currencyRepository = currencyRepository;
        this.demoSeedEnabled = demoSeedEnabled;
    }

    @EventListener
    public void on(ApplicationReadyEvent event) {
        if (!demoSeedEnabled) return;

        wipeBusinessDataExceptSystemAdmin();
        seedDemoData();
    }

    /**
     * Deletes every business row except the roles catalog, the currencies/measurement-unit
     * catalogs and the system admin user, in FK-safe order (children before parents).
     */
    private void wipeBusinessDataExceptSystemAdmin() {
        jdbcTemplate.update("DELETE FROM operation_logs");
        jdbcTemplate.update("DELETE FROM account_statement_details");
        jdbcTemplate.update("DELETE FROM account_statements");
        jdbcTemplate.update("DELETE FROM payment_allocations");
        jdbcTemplate.update("DELETE FROM payments");
        jdbcTemplate.update("DELETE FROM late_fees");
        jdbcTemplate.update("DELETE FROM installments");
        jdbcTemplate.update("DELETE FROM purchase_request_details");
        jdbcTemplate.update("DELETE FROM credit_purchase_requests");
        jdbcTemplate.update("DELETE FROM sale_details");
        jdbcTemplate.update("DELETE FROM credit_sales");
        jdbcTemplate.update("DELETE FROM credit_profiles");
        jdbcTemplate.update("DELETE FROM products");
        jdbcTemplate.update("DELETE FROM user_stores");
        jdbcTemplate.update("DELETE FROM users WHERE role_id NOT IN (SELECT id FROM roles WHERE name = 'SYSTEM_ADMIN')");
        jdbcTemplate.update("DELETE FROM stores");
        log.info("Demo seed: cleared existing business data (kept roles, currencies, measurement units and the system admin)");
    }

    private void seedDemoData() {
        var currencyId = currencyRepository.findAll().stream()
                .filter(currency -> DEMO_CURRENCY_CODE.equals(currency.getCode()))
                .findFirst()
                .map(currency -> currency.getId())
                .orElse(null);
        if (currencyId == null) {
            log.warn("Demo seed skipped: currency {} was not found", DEMO_CURRENCY_CODE);
            return;
        }

        var storeResult = storeCommandService.handle(new CreateStoreCommand(
                DEMO_RUC, "Bodega Demo Wayra S.A.C.", "Bodega Demo", "Av. Siempre Viva 123, Lima", "999999999"));
        if (!(storeResult instanceof Result.Success<Long, ?> storeSuccess)) {
            log.warn("Demo seed: could not create the demo store: {}", storeResult);
            return;
        }
        var storeId = storeSuccess.value();

        var storeAdminResult = userCommandService.handle(new CreateUserCommand(
                DEMO_STORE_ADMIN_EMAIL, "Ana", "Ramos", DEMO_PASSWORD, Roles.STORE_ADMIN));
        if (!(storeAdminResult instanceof Result.Success<Long, ?> storeAdminSuccess)) {
            log.warn("Demo seed: could not create the demo store admin: {}", storeAdminResult);
            return;
        }
        userCommandService.handle(new AssignUserToStoreCommand(storeAdminSuccess.value(), storeId));

        var clientResult = userCommandService.handle(new CreateUserCommand(
                DEMO_CLIENT_EMAIL, "Luis", "Torres", DEMO_PASSWORD, Roles.CLIENT));
        if (!(clientResult instanceof Result.Success<Long, ?> ignored)) {
            log.warn("Demo seed: could not create the demo client: {}", clientResult);
            return;
        }

        creditProfileCommandService.handle(new CreateCreditProfileCommand(
                storeId, DEMO_CLIENT_EMAIL,
                new InterestRate(new BigDecimal("45.0000000"), RateTypes.EFFECTIVE, null),
                new LateInterestRate(new BigDecimal("60.0000000"), RateTypes.EFFECTIVE),
                currencyId, new BigDecimal("500.00"), 90, 25, 5));

        productCommandService.handle(new CreateProductCommand(
                storeId, "Arroz Costeño 5kg", "Saco de arroz extra", ProductTypes.PRODUCT,
                "Distribuidora Lima", "Costeño", null, new BigDecimal("25.00"), new BigDecimal("28.00")));
        productCommandService.handle(new CreateProductCommand(
                storeId, "Aceite Primor 1L", "Botella de aceite vegetal", ProductTypes.PRODUCT,
                "Distribuidora Lima", "Primor", null, new BigDecimal("12.00"), new BigDecimal("14.00")));

        log.info("Demo seed: store '{}' ready. Store admin {} / client {} — password '{}'",
                DEMO_RUC, DEMO_STORE_ADMIN_EMAIL, DEMO_CLIENT_EMAIL, DEMO_PASSWORD);
    }
}
