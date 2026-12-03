package pe.edu.upc.center.creditotiendas.shared.application.internal.eventhandlers;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import pe.edu.upc.center.creditotiendas.billing.application.commandservices.BillingJobsCommandService;
import pe.edu.upc.center.creditotiendas.billing.application.commandservices.PaymentCommandService;
import pe.edu.upc.center.creditotiendas.billing.domain.model.commands.RegisterPaymentCommand;
import pe.edu.upc.center.creditotiendas.billing.domain.model.valueobjects.PaymentMethods;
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
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * Seeds a full demo dataset (several stores, store admins, many clients, products and heavy
 * credit activity) so a developer who just brought up the local Docker Postgres has enough data
 * to exercise every tab of the system-admin, store-admin and client (mobile) frontends without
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
    private static final BigDecimal CREDIT_LIMIT = new BigDecimal("500.00");
    private static final int MAX_TERM_DAYS = 90;
    private static final int STATEMENT_CUTOFF_DAY = 25; // same cutoffDay every seeded credit profile uses
    private static final int OVERDUE_BACKDATE_DAYS = 40; // > the ~30-day first-installment term, so it lands in the past

    private final JdbcTemplate jdbcTemplate;
    private final StoreCommandService storeCommandService;
    private final UserCommandService userCommandService;
    private final CreditProfileCommandService creditProfileCommandService;
    private final CreditSaleCommandService creditSaleCommandService;
    private final CreditPurchaseRequestCommandService creditPurchaseRequestCommandService;
    private final PaymentCommandService paymentCommandService;
    private final BillingJobsCommandService billingJobsCommandService;
    private final ProductCommandService productCommandService;
    private final CurrencyRepository currencyRepository;
    private final boolean demoSeedEnabled;

    public DemoDataApplicationReadyEventHandler(JdbcTemplate jdbcTemplate,
                                                 StoreCommandService storeCommandService,
                                                 UserCommandService userCommandService,
                                                 CreditProfileCommandService creditProfileCommandService,
                                                 CreditSaleCommandService creditSaleCommandService,
                                                 CreditPurchaseRequestCommandService creditPurchaseRequestCommandService,
                                                 PaymentCommandService paymentCommandService,
                                                 BillingJobsCommandService billingJobsCommandService,
                                                 ProductCommandService productCommandService,
                                                 CurrencyRepository currencyRepository,
                                                 @Value("${app.seed.demo-data.enabled:false}") boolean demoSeedEnabled) {
        this.jdbcTemplate = jdbcTemplate;
        this.storeCommandService = storeCommandService;
        this.userCommandService = userCommandService;
        this.creditProfileCommandService = creditProfileCommandService;
        this.creditSaleCommandService = creditSaleCommandService;
        this.creditPurchaseRequestCommandService = creditPurchaseRequestCommandService;
        this.paymentCommandService = paymentCommandService;
        this.billingJobsCommandService = billingJobsCommandService;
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
        // credit_sales.origin_purchase_request_id y credit_purchase_requests.generated_sale_id
        // se referencian mutuamente (FK circular). No se puede poner generated_sale_id en NULL
        // (ck_credit_purchase_requests_answer exige que las solicitudes APPROVED lo tengan), así
        // que se rompe el ciclo por el otro lado: se limpia origin_purchase_request_id para poder
        // borrar primero credit_purchase_requests y luego credit_sales sin dejar referencias colgando.
        jdbcTemplate.update("UPDATE credit_sales SET origin_purchase_request_id = NULL");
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

        var storeCredentials = new ArrayList<String>();
        var clientCredentials = new ArrayList<String>();

        var storeIds = seedStores();
        if (storeIds.size() < 10) {
            log.warn("Demo seed: could not create every demo store, aborting the rest of the seed");
            return;
        }

        var storeAdmins = seedStoreAdmins(storeIds, storeCredentials);
        if (storeAdmins.size() < 4) {
            log.warn("Demo seed: could not create every demo store admin, aborting the rest of the seed");
            return;
        }

        var productIdsByStore = seedProducts(storeIds);

        var clientCount = seedClientsAndCreditActivity(storeIds, productIdsByStore, currencyId, clientCredentials);

        var overdueCount = billingJobsCommandService.runOverdueSweep(LocalDate.now());
        var statementResult = billingJobsCommandService.runAccountStatementGeneration(LocalDate.now().withDayOfMonth(STATEMENT_CUTOFF_DAY));
        log.info("Demo seed: billing jobs ran at startup - {} cuotas marcadas OVERDUE (con su mora calculada), "
                + "estados de cuenta: {} elegibles / {} generados / {} saltados / {} fallidos",
                overdueCount, statementResult.eligibleProfiles(), statementResult.generated(),
                statementResult.skipped(), statementResult.failed());

        log.info("Demo seed ready. {} stores, {} store admins, {} client logins (all passwords '{}').\nAdmins de tienda:\n{}\nClientes:\n{}",
                storeIds.size(), storeAdmins.size(), clientCount, DEMO_PASSWORD,
                String.join("\n", storeCredentials), String.join("\n", clientCredentials));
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

    /** A handful of varied products per store; prices are also used below to size credit activity. */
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
     * 40 clients (4 per store), each with a credit profile at the store they shop at and at least
     * 3 real credit operations (sales and/or purchase requests), so every list/filter in the
     * store-admin and system-admin dashboards has rows to show, and the client mobile view has
     * data to render for any seeded login. Usage cycles through 4 patterns so a good share of
     * clients end up genuinely at (or a few soles from) their credit limit, others mid-usage with
     * a pending request, and others with a mix of approved/rejected requests — every credit-sale
     * call checks its {@code Result} so a rejected sale never passes silently.
     *
     * <p>Product indices below refer to {@code seedProducts}'s catalog: 0 = arroz (S/28.00),
     * 1 = aceite (S/14.00), 2 = azúcar (S/5.50), 3 = leche (S/4.80), 4 = detergente (S/11.00).</p>
     */
    private int seedClientsAndCreditActivity(List<Long> storeIds, List<List<Long>> productIdsByStore,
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
                {"fernando.castillo@creditotiendas.pe", "Fernando", "Castillo"},
                {"gabriela.flores@creditotiendas.pe", "Gabriela", "Flores"},
                {"ricardo.vargas@creditotiendas.pe", "Ricardo", "Vargas"},
                {"diana.quispe@creditotiendas.pe", "Diana", "Quispe"},
                {"raul.ramos@creditotiendas.pe", "Raúl", "Ramos"},
                {"teresa.salazar@creditotiendas.pe", "Teresa", "Salazar"},
                {"oscar.zapata@creditotiendas.pe", "Óscar", "Zapata"},
                {"silvia.ibanez@creditotiendas.pe", "Silvia", "Ibáñez"},
                {"enrique.cardenas@creditotiendas.pe", "Enrique", "Cárdenas"},
                {"claudia.medina@creditotiendas.pe", "Claudia", "Medina"},
                {"manuel.reyes@creditotiendas.pe", "Manuel", "Reyes"},
                {"beatriz.soto@creditotiendas.pe", "Beatriz", "Soto"},
                {"hugo.palomino@creditotiendas.pe", "Hugo", "Palomino"},
                {"elena.carrasco@creditotiendas.pe", "Elena", "Carrasco"},
                {"adrian.vega@creditotiendas.pe", "Adrián", "Vega"},
                {"marisol.herrera@creditotiendas.pe", "Marisol", "Herrera"},
                {"felipe.nunez@creditotiendas.pe", "Felipe", "Núñez"},
                {"ingrid.aguilar@creditotiendas.pe", "Ingrid", "Aguilar"},
                {"ruben.campos@creditotiendas.pe", "Rubén", "Campos"},
                {"nancy.rivas@creditotiendas.pe", "Nancy", "Rivas"},
                {"alvaro.montes@creditotiendas.pe", "Álvaro", "Montes"},
                {"gloria.cueva@creditotiendas.pe", "Gloria", "Cueva"},
                {"esteban.guerra@creditotiendas.pe", "Esteban", "Guerra"},
                {"milagros.pena@creditotiendas.pe", "Milagros", "Peña"},
                {"renato.ortiz@creditotiendas.pe", "Renato", "Ortiz"},
                {"yolanda.cano@creditotiendas.pe", "Yolanda", "Cano"},
                {"cristian.luna@creditotiendas.pe", "Cristian", "Luna"},
                {"norma.prado@creditotiendas.pe", "Norma", "Prado"},
                {"walter.zuniga@creditotiendas.pe", "Walter", "Zúñiga"},
                {"pilar.bravo@creditotiendas.pe", "Pilar", "Bravo"},
        };
        var rate = new InterestRate(new BigDecimal("45.0000000"), RateTypes.EFFECTIVE, null);
        var lateRate = new LateInterestRate(new BigDecimal("60.0000000"), RateTypes.EFFECTIVE);

        var byStore = new LinkedHashMap<Long, List<String>>();
        for (var storeId : storeIds) byStore.put(storeId, new ArrayList<>());
        var createdClients = 0;

        for (var i = 0; i < clients.length; i++) {
            var data = clients[i];
            var storeIndex = i / 4; // 4 clients per store, in order
            var storeId = storeIds.get(storeIndex);
            var productIds = productIdsByStore.get(storeIndex);

            var clientResult = userCommandService.handle(new CreateUserCommand(data[0], data[1], data[2], DEMO_PASSWORD, Roles.CLIENT));
            if (!(clientResult instanceof Result.Success<Long, ?> ignored)) {
                log.warn("Demo seed: could not create client {}: {}", data[0], clientResult);
                continue;
            }

            var profileResult = creditProfileCommandService.handle(new CreateCreditProfileCommand(
                    storeId, data[0], rate, lateRate, currencyId, CREDIT_LIMIT, MAX_TERM_DAYS, 25, 5));
            if (!(profileResult instanceof Result.Success<Long, ?> profileSuccess)) {
                log.warn("Demo seed: could not create credit profile for {}: {}", data[0], profileResult);
                continue;
            }
            var profileId = profileSuccess.value();
            var name = "%s %s".formatted(data[1], data[2]);
            activateRemoteRequestEligibility(profileId, productIds.get(3), name);
            var usageSummary = applyCreditPattern(i % 4, profileId, productIds, name, data[0]);

            byStore.get(storeId).add("  CLIENT | %s | %s | %s".formatted(name, data[0], usageSummary));
            createdClients++;
        }

        for (var entry : byStore.entrySet()) {
            credentials.add("Tienda %d:".formatted(entry.getKey()));
            credentials.addAll(entry.getValue());
        }
        return createdClients;
    }

    /**
     * Registers at least 3 credit operations for one profile, following one of 4 patterns chosen
     * by {@code patternIndex} (0..3). Every {@code handle} call checks its {@link Result} and logs
     * a warning on failure instead of assuming success, so a rejected sale is never silent.
     *
     * @return a short Spanish summary of what was seeded, for the credentials log
     */
    private String applyCreditPattern(int patternIndex, Long profileId, List<Long> productIds, String clientName, String email) {
        var arroz = productIds.get(0);
        var aceite = productIds.get(1);
        var azucar = productIds.get(2);
        var leche = productIds.get(3);
        var detergente = productIds.get(4);

        return switch (patternIndex) {
            // uso bajo: 1 venta al contado + 1 solicitud pendiente + 1 solicitud aprobada (se vuelve venta)
            case 0 -> {
                registerSale(profileId, SaleModalities.SINGLE_PAYMENT, 1, 0,
                        List.of(new RequestedItem(arroz, new BigDecimal("2.00"))), clientName, "venta al contado");
                createPendingRequest(profileId, List.of(new RequestedItem(aceite, new BigDecimal("2.00"))), clientName);
                approveNewRequest(profileId, List.of(new RequestedItem(azucar, new BigDecimal("3.00"))), clientName);
                yield "uso bajo: 1 venta al contado + 1 solicitud pendiente + 1 solicitud aprobada";
            }
            // uso medio: 1 venta en cuotas + 1 solicitud pendiente + 1 solicitud rechazada
            case 1 -> {
                registerSale(profileId, SaleModalities.INSTALLMENTS, 3, 0,
                        List.of(new RequestedItem(arroz, new BigDecimal("5.00")), new RequestedItem(aceite, new BigDecimal("3.00"))),
                        clientName, "venta en 3 cuotas");
                createPendingRequest(profileId, List.of(new RequestedItem(azucar, new BigDecimal("2.00"))), clientName);
                rejectNewRequest(profileId, List.of(new RequestedItem(leche, new BigDecimal("3.00"))), clientName,
                        "El cliente ya tiene una cuenta en cuotas activa");
                yield "uso medio en cuotas + 1 solicitud pendiente + 1 solicitud rechazada";
            }
            // solicitudes: 1 aprobada (venta generada) + 1 rechazada + 1 venta directa adicional
            case 2 -> {
                approveNewRequest(profileId, List.of(new RequestedItem(arroz, new BigDecimal("4.00"))), clientName);
                rejectNewRequest(profileId, List.of(new RequestedItem(aceite, new BigDecimal("10.00"))), clientName,
                        "Monto solicitado excede el uso recomendado para este cliente");
                registerSale(profileId, SaleModalities.SINGLE_PAYMENT, 1, 0,
                        List.of(new RequestedItem(detergente, new BigDecimal("2.00"))), clientName, "venta al contado adicional");
                yield "1 solicitud aprobada + 1 solicitud rechazada + 1 venta directa";
            }
            // al límite: 2 ventas que llevan el uso a ~98% del límite + 1 solicitud pendiente pequeña;
            // la venta al contado además se deja vencida (y en mora) para poblar esas pantallas
            default -> {
                var saleId = registerSale(profileId, SaleModalities.SINGLE_PAYMENT, 1, 0,
                        List.of(new RequestedItem(arroz, new BigDecimal("10.00"))), clientName, "venta al contado grande");
                backdateSaleDueDate(saleId, OVERDUE_BACKDATE_DAYS);
                registerSale(profileId, SaleModalities.INSTALLMENTS, 3, 0,
                        List.of(new RequestedItem(aceite, new BigDecimal("15.00"))), clientName, "venta en cuotas al límite");
                createPendingRequest(profileId, List.of(new RequestedItem(azucar, new BigDecimal("1.00"))), clientName);
                yield "AL LÍMITE DE CRÉDITO (~S/490 de S/" + CREDIT_LIMIT + ") + en mora + 1 solicitud pendiente";
            }
        };
    }

    private Long registerSale(Long profileId, SaleModalities modality, int installmentCount, int graceDays,
                               List<RequestedItem> items, String clientName, String label) {
        var result = creditSaleCommandService.handle(new RegisterCreditSaleCommand(profileId, modality, installmentCount, graceDays, items));
        if (result instanceof Result.Success<Long, ?> success) {
            return success.value();
        }
        log.warn("Demo seed: could not register {} for {} (profile {}): {}", label, clientName, profileId, result);
        return null;
    }

    /**
     * Pushes every installment of a sale back by {@code daysAgo} days so the next overdue sweep
     * (run once at the end of the seed) finds something real to mark {@code OVERDUE} and cost a
     * late fee, instead of every seeded installment sitting safely in the future.
     */
    private void backdateSaleDueDate(Long creditSaleId, int daysAgo) {
        if (creditSaleId == null) return;
        jdbcTemplate.update("UPDATE installments SET due_date = due_date - ? WHERE credit_sale_id = ?", daysAgo, creditSaleId);
    }

    /**
     * US-08 remote purchase requests require at least one of the profile's sales to already be
     * {@code PAID_ON_TIME} ({@link pe.edu.upc.center.creditotiendas.creditmanagement.domain.services.PurchaseRequestEligibilityPolicy}).
     * Registers a tiny single-payment sale and immediately pays its only installment today
     * (before its due date) so every seeded profile is eligible for the purchase-request
     * patterns below. The paid installment's capital stops counting as pending credit right
     * away, so this does not eat into the credit limit used by the patterns that follow.
     */
    private void activateRemoteRequestEligibility(Long profileId, Long cheapProductId, String clientName) {
        var saleResult = creditSaleCommandService.handle(new RegisterCreditSaleCommand(
                profileId, SaleModalities.SINGLE_PAYMENT, 1, 0,
                List.of(new RequestedItem(cheapProductId, new BigDecimal("1.00")))));
        if (!(saleResult instanceof Result.Success<Long, ?> saleSuccess)) {
            log.warn("Demo seed: could not register the activation sale for {} (profile {}): {}", clientName, profileId, saleResult);
            return;
        }
        var installmentId = jdbcTemplate.queryForObject(
                "SELECT id FROM installments WHERE credit_sale_id = ?", Long.class, saleSuccess.value());
        var paymentResult = paymentCommandService.handle(new RegisterPaymentCommand(
                profileId, List.of(installmentId), LocalDate.now(), PaymentMethods.CASH, "Activación de elegibilidad demo"));
        if (!(paymentResult instanceof Result.Success<?, ?>)) {
            log.warn("Demo seed: could not pay the activation installment for {} (profile {}): {}", clientName, profileId, paymentResult);
        }
    }

    private void createPendingRequest(Long profileId, List<RequestedItem> items, String clientName) {
        var result = creditPurchaseRequestCommandService.handle(new CreateCreditPurchaseRequestCommand(profileId, items));
        if (!(result instanceof Result.Success<Long, ?>)) {
            log.warn("Demo seed: could not create pending purchase request for {} (profile {}): {}", clientName, profileId, result);
        }
    }

    private void approveNewRequest(Long profileId, List<RequestedItem> items, String clientName) {
        var requestResult = creditPurchaseRequestCommandService.handle(new CreateCreditPurchaseRequestCommand(profileId, items));
        if (!(requestResult instanceof Result.Success<Long, ?> requestSuccess)) {
            log.warn("Demo seed: could not create purchase request to approve for {} (profile {}): {}", clientName, profileId, requestResult);
            return;
        }
        var approveResult = creditPurchaseRequestCommandService.handle(new ApproveCreditPurchaseRequestCommand(requestSuccess.value()));
        if (!(approveResult instanceof Result.Success<?, ?>)) {
            log.warn("Demo seed: could not approve purchase request {} for {}: {}", requestSuccess.value(), clientName, approveResult);
        }
    }

    private void rejectNewRequest(Long profileId, List<RequestedItem> items, String clientName, String reason) {
        var requestResult = creditPurchaseRequestCommandService.handle(new CreateCreditPurchaseRequestCommand(profileId, items));
        if (!(requestResult instanceof Result.Success<Long, ?> requestSuccess)) {
            log.warn("Demo seed: could not create purchase request to reject for {} (profile {}): {}", clientName, profileId, requestResult);
            return;
        }
        var rejectResult = creditPurchaseRequestCommandService.handle(new RejectCreditPurchaseRequestCommand(requestSuccess.value(), reason));
        if (!(rejectResult instanceof Result.Success<?, ?>)) {
            log.warn("Demo seed: could not reject purchase request {} for {}: {}", requestSuccess.value(), clientName, rejectResult);
        }
    }
}
