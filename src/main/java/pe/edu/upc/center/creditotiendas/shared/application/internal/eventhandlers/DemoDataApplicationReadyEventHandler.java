package pe.edu.upc.center.creditotiendas.shared.application.internal.eventhandlers;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import pe.edu.upc.center.creditotiendas.creditmanagement.application.commandservices.CreditProfileCommandService;
import pe.edu.upc.center.creditotiendas.creditmanagement.application.commandservices.CreditPurchaseRequestCommandService;
import pe.edu.upc.center.creditotiendas.creditmanagement.application.commandservices.CreditSaleCommandService;
import pe.edu.upc.center.creditotiendas.creditmanagement.domain.model.commands.ApproveCreditPurchaseRequestCommand;
import pe.edu.upc.center.creditotiendas.creditmanagement.domain.model.commands.CreateCreditProfileCommand;
import pe.edu.upc.center.creditotiendas.creditmanagement.domain.model.commands.CreateCreditPurchaseRequestCommand;
import pe.edu.upc.center.creditotiendas.creditmanagement.domain.model.commands.RegisterCreditSaleCommand;
import pe.edu.upc.center.creditotiendas.creditmanagement.domain.model.commands.RejectCreditPurchaseRequestCommand;
import pe.edu.upc.center.creditotiendas.creditmanagement.domain.model.valueobjects.InterestRate;
import pe.edu.upc.center.creditotiendas.creditmanagement.domain.model.valueobjects.LateInterestRate;
import pe.edu.upc.center.creditotiendas.creditmanagement.domain.model.valueobjects.RateTypes;
import pe.edu.upc.center.creditotiendas.creditmanagement.domain.model.valueobjects.RequestedItem;
import pe.edu.upc.center.creditotiendas.creditmanagement.domain.model.valueobjects.SaleModalities;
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
import java.util.ArrayList;
import java.util.List;

/**
 * Seeds a full demo dataset (several stores, store admins, clients, products and credit
 * activity) so a developer who just brought up the local Docker Postgres has enough data to
 * exercise every tab of the system-admin, store-admin and client (mobile) frontends without
 * creating anything by hand first.
 *
 * <p>Gated by {@code DEMO_SEED_ENABLED} (never set on Render), never the active profile, so this
 * can never run against a real deployment. On every startup where it is enabled, it wipes all
 * business data (stores, users other than the system admin, products, credit profiles, sales,
 * billing and audit rows) and recreates the demo data fresh, so the logins below always work.</p>
 *
 * <p>Runs after {@code iamApplicationReadyEventHandler} and {@code storeManagementApplicationReadyEventHandler}
 * (roles and currencies must exist first).</p>
 */
@Slf4j
@Service("demoDataApplicationReadyEventHandler")
@Order(3)
public class DemoDataApplicationReadyEventHandler {

    private static final String DEMO_PASSWORD = "Demo1234";
    private static final String DEMO_CURRENCY_CODE = "PEN";

    private final JdbcTemplate jdbcTemplate;
    private final StoreCommandService storeCommandService;
    private final UserCommandService userCommandService;
    private final CreditProfileCommandService creditProfileCommandService;
    private final CreditSaleCommandService creditSaleCommandService;
    private final CreditPurchaseRequestCommandService creditPurchaseRequestCommandService;
    private final ProductCommandService productCommandService;
    private final CurrencyRepository currencyRepository;
    private final boolean demoSeedEnabled;

    public DemoDataApplicationReadyEventHandler(JdbcTemplate jdbcTemplate,
                                                 StoreCommandService storeCommandService,
                                                 UserCommandService userCommandService,
                                                 CreditProfileCommandService creditProfileCommandService,
                                                 CreditSaleCommandService creditSaleCommandService,
                                                 CreditPurchaseRequestCommandService creditPurchaseRequestCommandService,
                                                 ProductCommandService productCommandService,
                                                 CurrencyRepository currencyRepository,
                                                 @Value("${app.seed.demo-data.enabled:false}") boolean demoSeedEnabled) {
        this.jdbcTemplate = jdbcTemplate;
        this.storeCommandService = storeCommandService;
        this.userCommandService = userCommandService;
        this.creditProfileCommandService = creditProfileCommandService;
        this.creditSaleCommandService = creditSaleCommandService;
        this.creditPurchaseRequestCommandService = creditPurchaseRequestCommandService;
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

        var credentials = new ArrayList<String>();

        var storeIds = seedStores();
        if (storeIds.size() < 10) {
            log.warn("Demo seed: could not create every demo store, aborting the rest of the seed");
            return;
        }

        var storeAdmins = seedStoreAdmins(storeIds, credentials);
        if (storeAdmins.size() < 4) {
            log.warn("Demo seed: could not create every demo store admin, aborting the rest of the seed");
            return;
        }

        var productIdsByStore = seedProducts(storeIds);

        seedClientsAndCreditActivity(storeIds, productIdsByStore, currencyId, credentials);

        log.info("Demo seed ready. Logins (all passwords '{}'):\n{}", DEMO_PASSWORD, String.join("\n", credentials));
    }

    /** 10 stores ("comercios"), all under the single existing system admin. */
    private List<Long> seedStores() {
        var storeIds = new ArrayList<Long>();
        var stores = new String[][]{
                {"20100000001", "Bodega Don Mario S.A.C.", "Bodega Don Mario", "Av. Los Olivos 100, Lima"},
                {"20100000002", "Minimarket La Esquina E.I.R.L.", "Minimarket La Esquina", "Jr. Las Flores 220, Lima"},
                {"20100000003", "Bodega Santa Rosa S.A.C.", "Bodega Santa Rosa", "Av. Grau 340, Lima"},
                {"20100000004", "Comercial Los Andes S.A.C.", "Comercial Los Andes", "Jr. Ayacucho 455, Arequipa"},
                {"20100000005", "Bodega El Progreso E.I.R.L.", "Bodega El Progreso", "Av. Sol 88, Cusco"},
                {"20100000006", "Minimarket San José S.A.C.", "Minimarket San José", "Jr. Tacna 512, Trujillo"},
                {"20100000007", "Bodega La Familia S.A.C.", "Bodega La Familia", "Av. Pardo 77, Chiclayo"},
                {"20100000008", "Comercial Virgen del Carmen E.I.R.L.", "Comercial Virgen del Carmen", "Jr. Lima 210, Piura"},
                {"20100000009", "Bodega Nuevo Amanecer S.A.C.", "Bodega Nuevo Amanecer", "Av. Brasil 330, Lima"},
                {"20100000010", "Minimarket El Trébol S.A.C.", "Minimarket El Trébol", "Jr. Cajamarca 150, Huancayo"},
        };
        for (var store : stores) {
            var result = storeCommandService.handle(new CreateStoreCommand(store[0], store[1], store[2], store[3], "999000111"));
            if (result instanceof Result.Success<Long, ?> success) {
                storeIds.add(success.value());
            } else {
                log.warn("Demo seed: could not create store {}: {}", store[2], result);
            }
        }
        return storeIds;
    }

    /** 4 store admins; the 10 stores are distributed across them (3/3/2/2). */
    private List<Long> seedStoreAdmins(List<Long> storeIds, List<String> credentials) {
        var storeAdminIds = new ArrayList<Long>();
        var storeAdmins = new String[][]{
                {"ana.ramos@creditotiendas.pe", "Ana", "Ramos"},
                {"carlos.quispe@creditotiendas.pe", "Carlos", "Quispe"},
                {"maria.flores@creditotiendas.pe", "María", "Flores"},
                {"jorge.vargas@creditotiendas.pe", "Jorge", "Vargas"},
        };
        var storeIdsPerAdmin = List.of(
                storeIds.subList(0, 3),
                storeIds.subList(3, 6),
                storeIds.subList(6, 8),
                storeIds.subList(8, 10));

        for (var i = 0; i < storeAdmins.length; i++) {
            var data = storeAdmins[i];
            var result = userCommandService.handle(new CreateUserCommand(data[0], data[1], data[2], DEMO_PASSWORD, Roles.STORE_ADMIN));
            if (!(result instanceof Result.Success<Long, ?> success)) {
                log.warn("Demo seed: could not create store admin {}: {}", data[0], result);
                continue;
            }
            var userId = success.value();
            storeAdminIds.add(userId);
            var assignedStores = storeIdsPerAdmin.get(i);
            for (var storeId : assignedStores) {
                userCommandService.handle(new AssignUserToStoreCommand(userId, storeId));
            }
            credentials.add("STORE_ADMIN  | %s %s | %s | tiendas asignadas: %d".formatted(data[1], data[2], data[0], assignedStores.size()));
        }
        return storeAdminIds;
    }

    /** A handful of varied products per store. */
    private List<List<Long>> seedProducts(List<Long> storeIds) {
        var catalog = new Object[][]{
                {"Arroz Costeño 5kg", "Saco de arroz extra", ProductTypes.PRODUCT, "25.00", "28.00"},
                {"Aceite Primor 1L", "Botella de aceite vegetal", ProductTypes.PRODUCT, "12.00", "14.00"},
                {"Azúcar Rubia 1kg", "Bolsa de azúcar rubia", ProductTypes.PRODUCT, "4.50", "5.50"},
                {"Leche Gloria Lata", "Lata de leche evaporada", ProductTypes.PRODUCT, "4.00", "4.80"},
                {"Detergente Ariel 1kg", "Bolsa de detergente en polvo", ProductTypes.PRODUCT, "9.00", "11.00"},
                {"Gaseosa Inca Kola 1.5L", "Botella de gaseosa", ProductTypes.PRODUCT, "6.50", "7.80"},
                {"Pollo Entero (kg)", "Pollo fresco por kilo", ProductTypes.PRODUCT, "11.00", "13.50"},
                {"Recarga de delivery", "Servicio de entrega a domicilio", ProductTypes.SERVICE, "3.00", "5.00"},
        };
        var productIdsByStore = new ArrayList<List<Long>>();
        for (var storeId : storeIds) {
            var productIds = new ArrayList<Long>();
            for (var item : catalog) {
                var result = productCommandService.handle(new CreateProductCommand(
                        storeId, (String) item[0], (String) item[1], (ProductTypes) item[2],
                        "Distribuidora Lima", null, null,
                        new BigDecimal((String) item[3]), new BigDecimal((String) item[4])));
                if (result instanceof Result.Success<Long, ?> success) {
                    productIds.add(success.value());
                } else {
                    log.warn("Demo seed: could not create product {} for store {}: {}", item[0], storeId, result);
                }
            }
            productIdsByStore.add(productIds);
        }
        return productIdsByStore;
    }

    /**
     * 10 clients spread across the stores, each with one credit profile at the store they
     * shop at. Credit usage is deliberately varied: fresh accounts with no activity, mid-usage
     * accounts with a pending purchase request and/or a resolved one, and accounts sitting at
     * (or very near) their credit limit, so every state is visible on both admin dashboards and
     * the client's own view.
     */
    private void seedClientsAndCreditActivity(List<Long> storeIds, List<List<Long>> productIdsByStore,
                                                Long currencyId, List<String> credentials) {
        var clients = new String[][]{
                {"lucia.gomez@creditotiendas.pe", "Lucía", "Gómez"},
                {"pedro.sanchez@creditotiendas.pe", "Pedro", "Sánchez"},
                {"rosa.diaz@creditotiendas.pe", "Rosa", "Díaz"},
                {"miguel.rojas@creditotiendas.pe", "Miguel", "Rojas"},
                {"carmen.paredes@creditotiendas.pe", "Carmen", "Paredes"},
                {"javier.chavez@creditotiendas.pe", "Javier", "Chávez"},
                {"patricia.leon@creditotiendas.pe", "Patricia", "León"},
                {"luis.torres@creditotiendas.pe", "Luis", "Torres"},
                {"sandra.mamani@creditotiendas.pe", "Sandra", "Mamani"},
                {"victor.huaman@creditotiendas.pe", "Víctor", "Huamán"},
        };
        // every client shops at a different store, round-robin across the 10 stores
        var rate = new InterestRate(new BigDecimal("45.0000000"), RateTypes.EFFECTIVE, null);
        var lateRate = new LateInterestRate(new BigDecimal("60.0000000"), RateTypes.EFFECTIVE);

        for (var i = 0; i < clients.length; i++) {
            var data = clients[i];
            var storeId = storeIds.get(i);
            var productIds = productIdsByStore.get(i);

            var clientResult = userCommandService.handle(new CreateUserCommand(data[0], data[1], data[2], DEMO_PASSWORD, Roles.CLIENT));
            if (!(clientResult instanceof Result.Success<Long, ?> ignored)) {
                log.warn("Demo seed: could not create client {}: {}", data[0], clientResult);
                continue;
            }

            var creditLimit = new BigDecimal("500.00");
            var profileResult = creditProfileCommandService.handle(new CreateCreditProfileCommand(
                    storeId, data[0], rate, lateRate, currencyId, creditLimit, 90, 25, 5));
            if (!(profileResult instanceof Result.Success<Long, ?> profileSuccess)) {
                log.warn("Demo seed: could not create credit profile for {}: {}", data[0], profileResult);
                continue;
            }
            var profileId = profileSuccess.value();
            var riceProductId = productIds.get(0);
            var oilProductId = productIds.get(1);

            var usageSummary = switch (i % 5) {
                // fresh account, no activity at all
                case 0 -> "sin actividad (crédito disponible completo)";
                // one single-payment sale, well below the limit
                case 1 -> {
                    creditSaleCommandService.handle(new RegisterCreditSaleCommand(
                            profileId, SaleModalities.SINGLE_PAYMENT, 1, 0,
                            List.of(new RequestedItem(riceProductId, new BigDecimal("2.00")))));
                    yield "1 venta al contado, uso bajo";
                }
                // an installment sale at mid usage, plus a pending purchase request
                case 2 -> {
                    creditSaleCommandService.handle(new RegisterCreditSaleCommand(
                            profileId, SaleModalities.INSTALLMENTS, 3, 0,
                            List.of(new RequestedItem(riceProductId, new BigDecimal("5.00")),
                                    new RequestedItem(oilProductId, new BigDecimal("3.00")))));
                    creditPurchaseRequestCommandService.handle(new CreateCreditPurchaseRequestCommand(
                            profileId, List.of(new RequestedItem(oilProductId, new BigDecimal("2.00")))));
                    yield "uso medio en cuotas + 1 solicitud pendiente";
                }
                // a purchase request that gets approved into a sale, then another left pending
                case 3 -> {
                    var requestResult = creditPurchaseRequestCommandService.handle(new CreateCreditPurchaseRequestCommand(
                            profileId, List.of(new RequestedItem(riceProductId, new BigDecimal("4.00")))));
                    if (requestResult instanceof Result.Success<Long, ?> requestSuccess) {
                        creditPurchaseRequestCommandService.handle(new ApproveCreditPurchaseRequestCommand(requestSuccess.value()));
                    }
                    var rejectedResult = creditPurchaseRequestCommandService.handle(new CreateCreditPurchaseRequestCommand(
                            profileId, List.of(new RequestedItem(oilProductId, new BigDecimal("10.00")))));
                    if (rejectedResult instanceof Result.Success<Long, ?> rejectedSuccess) {
                        creditPurchaseRequestCommandService.handle(new RejectCreditPurchaseRequestCommand(
                                rejectedSuccess.value(), "Monto solicitado excede el crédito disponible del cliente"));
                    }
                    yield "1 solicitud aprobada (venta generada) + 1 solicitud rechazada";
                }
                // near/at the credit limit: a big single-payment sale close to the S/500 limit
                default -> {
                    creditSaleCommandService.handle(new RegisterCreditSaleCommand(
                            profileId, SaleModalities.SINGLE_PAYMENT, 1, 0,
                            List.of(new RequestedItem(riceProductId, new BigDecimal("18.00")))));
                    yield "venta al límite de crédito (uso ~" + creditLimit + ")";
                }
            };

            credentials.add("CLIENT       | %s %s | %s | tienda %d | %s".formatted(data[1], data[2], data[0], storeId, usageSummary));
        }
    }
}
