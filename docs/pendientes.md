# Pendientes y decisiones abiertas

**Regla de mantenimiento de esta documentación:** todo cambio de código en un BC actualiza, en
el mismo set de commits, este archivo (`docs/pendientes.md`) **y** el `docs/estado-<bc>.md` de
ese BC (piezas clave, tabla de endpoints, tests propios, sección "Pendiente de este BC") —
nunca solo uno de los dos.

## Pendientes activos

- **"Pagos" reportado sin valores/filtro funcionando pese a tener datos reales** — hay 40 filas
  reales en la base (los pagos de activación que crea el seed). Si la pantalla de Pagos no
  muestra nada pese a eso, es un problema de frontend (fetch al endpoint incorrecto, filtro mal
  armado, o similar) y no de falta de datos — pendiente de diagnosticar con el equipo de
  frontend, ya que el backend no es responsable aquí.
- **Confirmado: editar/desactivar SÍ existe en todas las pantallas de admin de tienda** (no falta
  ningún endpoint ahí, patrón consistente "nunca hard-delete, siempre `.../status`" en todo el
  backend): perfiles de crédito (`PUT /api/v1/credit-profiles/{id}` +
  `PATCH .../status`), productos (`PUT /api/v1/products/{id}` + `PATCH .../status`), tiendas
  (`PUT /api/v1/stores/{id}` + `PATCH .../status`). Si en el frontend de admin de tienda falta el
  botón en alguna de estas tres pantallas, es un hueco de UI, no de API.
- **Gestión de admins de tienda desde el panel de System Admin: falta UI, el backend ya existe.**
  El super admin no tiene en el frontend dónde asignar/quitar tiendas a un `STORE_ADMIN` ya
  creado, ni dónde ver a qué tienda(s) pertenece. Endpoints ya construidos y funcionando (los usa
  el propio seed de demo):
  - `POST /api/v1/users` — crear admin de tienda o cliente (`role`: `STORE_ADMIN`/`CLIENT`).
  - `POST /api/v1/users/{userId}/stores` — asignar una tienda a un admin (`{ "storeId": N }`,
    repetir por cada tienda).
  - `DELETE /api/v1/users/{userId}/stores/{storeId}` — quitarle una tienda.
  - `GET /api/v1/users/{userId}` y `GET /api/v1/users` — ya devuelven `storeIds: [Long]` en
    `UserResource`, el dato para mapear "admin → sus tiendas" ya está expuesto, solo falta
    pintarlo.
  - `PUT /api/v1/users/{userId}` — editar nombre/apellido (no email, password ni rol).
  - `PATCH /api/v1/users/{userId}/status` — activar/desactivar (soft-delete: bloquea login vía
    `UserDetailsImpl` y los permisos de `IamContextFacadeImpl`, no borra nada).
  - `DELETE /api/v1/users/{userId}` — eliminación real/hard-delete, `SYSTEM_ADMIN` únicamente.
    Ver "Resueltas" abajo.
- **Credenciales de demo fijas en código** (`DemoDataApplicationReadyEventHandler`). Ampliado de
  nuevo tras feedback de que el volumen se veía pobre en el frontend: ahora siembra 10 tiendas,
  4 store admins (con 2-3 tiendas cada uno, sin cambios) y **40 clientes** (4 por tienda), todos
  con contraseña `Demo1234`. Cada cliente tiene como mínimo 3 operaciones de crédito reales
  (ventas y/o solicitudes), cicladas en 4 patrones: uso bajo (venta al contado + solicitud
  pendiente + solicitud aprobada), uso medio (venta en 3 cuotas + solicitud pendiente +
  solicitud rechazada), mezcla de solicitudes (aprobada + rechazada + venta directa) y **al
  límite de crédito** (dos ventas que suman ~S/490 de S/500 + una solicitud pendiente pequeña) —
  1 de cada 4 clientes (10 de 40) queda genuinamente al límite. Se corrigió además un bug real:
  la primera versión intentaba una venta de S/504 contra un límite de S/500, que el dominio
  rechaza (`CreditProfile.saleRejectionReason`) — como el código no revisaba el `Result` de esa
  llamada, la venta nunca se creó y el cliente "al límite" aparecía con el crédito intacto en el
  frontend. Ahora **todas** las llamadas a `creditSaleCommandService`/
  `creditPurchaseRequestCommandService` en el seed revisan su `Result` y loguean un `log.warn`
  si fallan, para que un rechazo silencioso nunca vuelva a pasar desapercibido. Esa misma
  revisión destapó un segundo bug: una `CreditPurchaseRequest` remota (US-08) exige que el
  perfil ya tenga al menos una venta `PAID_ON_TIME`
  (`PurchaseRequestEligibilityPolicy.NO_SALE_PAID_ON_TIME`), regla que ningún cliente demo
  cumplía (nadie tenía pagos), así que toda solicitud fallaba en silencio — es la causa real de
  que casi no se vieran pedidos en el frontend. Ahora cada perfil arranca con una venta de
  activación mínima (S/4.80) que se paga de inmediato vía `paymentCommandService`
  (`RegisterPaymentCommand`, antes de la fecha de vencimiento ⇒ `PAID_ON_TIME`), dejando el
  perfil elegible para solicitudes sin afectar el crédito disponible de los patrones que siguen
  (la cuota pagada deja de contar como capital pendiente). Verificado contra Postgres real en
  Docker: 40 clientes, 110 ventas, 70 solicitudes, 40 pagos de activación, cero `log.warn` en el
  arranque, y los 10 clientes "al límite" confirmados en S/490.00 de capital pendiente sobre un
  límite de S/500.00. El log de arranque imprime la tabla completa de logins agrupada por
  tienda. Sigue siendo intencional
  tenerlas hardcodeadas (datos de prueba, no secretos reales) pero si se quiere evitar
  hardcodear incluso eso, habría que moverlas a variables de entorno igual que
  `ADMIN_EMAIL`/`ADMIN_PASSWORD`.
  **Ahora además dispara los dos jobs de Billing al final del seed** (inyecta
  `BillingJobsCommandService`, el mismo que usa `AdminBillingJobsController`): la venta "al
  contado grande" de los 10 clientes "al límite" se backdatea 40 días (`backdateSaleDueDate`,
  UPDATE directo sobre `installments.due_date`, ya que el dominio no acepta una fecha de venta
  explícita) para que caiga antes de hoy, luego `runOverdueSweep(LocalDate.now())` la marca
  `OVERDUE` y calcula su mora, y `runAccountStatementGeneration` corre con el día forzado a 25
  (el `cutoffDay` de todos los perfiles demo) para generar el estado de cuenta de los 40 de una
  vez. Verificado contra Postgres real en Docker: 10 cuotas marcadas `OVERDUE` (con su
  `late_fee`), 40/40 estados de cuenta generados, 0 saltados, 0 fallidos. Antes de este cambio
  `late_fees`, `account_statements` y `account_statement_details` quedaban en 0 filas porque
  esos datos solo se generan por el scheduler de Billing o a mano vía
  `POST /api/v1/admin/billing/jobs/{overdue-sweep,account-statements}`, y el seed nunca los
  disparaba. De paso se corrigió un bug cosmético: el log de arranque reportaba "50 client
  logins" en vez de 40 porque contaba también las 10 líneas de encabezado "Tienda N:" que
  agrupan el log por tienda.
- **Proveedor Redis elegido: Upstash.** Ver "Redis" en `docs/estado-store.md`:
  `REDIS_HOST`/`REDIS_PORT`/`REDIS_PASSWORD`/`REDIS_SSL_ENABLED` con default `localhost`/`false`
  en todos los perfiles, así que la app arranca igual sin Redis real (solo no cachea). Base de
  Upstash ya creada; las cuatro variables en Render (`REDIS_SSL_ENABLED=true`, Upstash exige
  TLS) las carga el equipo directamente en el dashboard de Render, no desde el repo. En local
  ya no depende de instalar Redis a mano: `docker-compose.yml` levanta Postgres + Redis + la app
  contenedorizada (`docker compose up --build`) sin TLS.
- **Scheduler de Billing: falta probar contra Postgres real con el cron real disparándose** (solo
  se probó end-to-end vía los nuevos endpoints admin, no esperando a medianoche en prod). Ver
  "Resueltas" → endpoint admin para disparar los jobs manualmente.
- **Fórmula de "purchases del período" en `AccountStatement` es aproximada** (suma de capital
  de cuotas que vencen en el rango, no el monto real de las ventas registradas en el período).
  Si se quiere el monto real, hay que exponer eso en la fachada de Credit
  (`CreditManagementContextFacade`).
- **Credit no escucha sus propios eventos.** `CreditSaleRegisteredEventHandler` vive en
  Billing, no en Credit Management. Si Credit necesita reaccionar a sus propios eventos en el
  futuro, hay que agregarle su propio `@EventListener`.
- **US-15 (ayuda financiera):** contenido fijo en el frontend, como permite la US.
- **Subida real a Cloudinary sin probar con imagen válida.** Solo se verificó que Cloudinary
  rechaza un archivo falso (`Invalid image file`). No se subió una imagen real para no publicar
  archivos en la cuenta sin permiso.
- **Reglas opcionales no aplicadas** (no las pide el enunciado):
  - dígito verificador del RUC (SUNAT);
  - precio crédito ≥ precio contado.
- **Dependencia mutua IAM ↔ Store** vía ACL. IAM pregunta si la tienda está activa; Store
  pregunta si el usuario está vinculado. No hay ciclo de beans y la app arranca, pero hay que
  tenerlo presente.
- **`@DataJpaTest` necesita `@Import(JpaAuditingConfiguration.class)`.** `@EnableJpaAuditing`
  vive en `shared/infrastructure/persistence/jpa/configuration/JpaAuditingConfiguration`, no en
  `Main` (en `Main` rompe los `@WebMvcTest`). Los test slices no escanean `@Configuration`, así
  que sin el `@Import` `createdAt`/`updatedAt` quedan `null` y el insert falla por
  `nullable = false`. Esto contradice el checklist de la guía ("Main lleva
  `@EnableJpaAuditing`") a propósito.
- **Variables nuevas:**
  - En el `.env` local: `ADMIN_EMAIL` y `ADMIN_PASSWORD` (sin ellas, en dev nadie puede iniciar
    sesión).
  - En Render: `CORS_ALLOWED_ORIGINS` (obligatoria en prod, sin default; si falta, la app no
    arranca), `ADMIN_EMAIL` y `ADMIN_PASSWORD`.
- **Sin límite de intentos en `/sign-in`** (fuerza bruta). No lo pide el enunciado; mejora
  opcional.
- **Deploy a prod: solo quedan pasos externos, ya en curso.** El `Dockerfile` multi-stage
  (`eclipse-temurin:21-jdk-alpine` → `-jre-alpine`), el `docker-compose.yml` para levantar el
  stack completo en local (Postgres + Redis + la app) y el workflow de GitHub Actions
  (`.github/workflows/ci-cd.yml`: build → test (`./mvnw verify`) → deploy a Render vía Deploy
  Hook en push a `master`) ya existen en el repo. Proyecto Supabase y base Upstash ya creados.
  Falta, fuera del repo y a cargo del equipo directamente en los dashboards: (1) Web Service en
  Render con todas las env vars (`DATABASE_URL/USER/PASSWORD`, `JWT_SECRET`,
  `CORS_ALLOWED_ORIGINS`, `CLOUDINARY_URL`, `REDIS_HOST/PORT/PASSWORD`,
  `REDIS_SSL_ENABLED=true`, `ADMIN_EMAIL`, `ADMIN_PASSWORD`); (2) su Deploy Hook agregado como
  secret `RENDER_DEPLOY_HOOK` en GitHub para que el workflow pueda dispararlo. Nada de esto
  requiere cambios de código.

## Decisiones abiertas

Ninguna por ahora.

## Resueltas

- **`DELETE /api/v1/users/{userId}` (hard-delete real de un usuario).** Decisión de producto:
  bloquear con 409 si tiene datos asociados, nunca eliminación en cascada. `SYSTEM_ADMIN`
  únicamente (`@PreAuthorize("hasRole('SYSTEM_ADMIN')")`); no se puede borrar al propio sistema
  admin ni a un usuario con tiendas asignadas (`user.getActiveStoreIds()`) o con perfiles de
  crédito (`ExternalCreditService.hasCreditProfiles`, nueva dirección de ACL **IAM → Credit
  Management** — se agrega `hasCreditProfilesForUser(Long userId)` a
  `CreditManagementContextFacade`). `UserRepository.deleteById` hace el borrado físico en
  `UserCommandServiceImpl.handle(DeleteUserCommand)` solo si ambas guardas pasan. Al crear el
  ACL wrapper (`iam/application/internal/outboundservices/acl/ExternalCreditService`) con
  `@Service` sin nombre, Spring Boot tiró `ConflictingBeanDefinitionException` contra el
  `ExternalCreditService` de Billing (mismo simple class name, ambos `@Service` por defecto se
  llaman `externalCreditService`) — ya existía el mismo choque resuelto antes para Store
  Management (`@Service("storeManagementExternalCreditService")`); se aplicó el mismo patrón acá
  con `@Service("iamExternalCreditService")`. Rama `feat/iam-hard-delete-user`, suite completa en
  verde. Ver detalle en `docs/estado-iam.md`.

- **`GET /api/v1/account-statements/{id}` ya no acepta cualquier usuario autenticado.** Tenía
  `@PreAuthorize("isAuthenticated()")` sin verificar dueño del perfil a nivel de autorización —
  cualquier STORE_ADMIN o CLIENT podía leer el estado de cuenta de cualquier otro perfil
  adivinando el id. Nuevo bean `BillingAuthorization` (`billing/infrastructure/security/`)
  resuelve el `creditProfileId` del estado de cuenta y delega en
  `CreditAuthorization.canAccessProfile`. Rama `fix/account-statement-authorization`, 203/203
  tests en verde. Ver detalle en `docs/estado-billing.md`.

- **Seed de datos de demo en Docker local.** `DemoDataApplicationReadyEventHandler`
  (`shared/application/internal/eventhandlers`), activado solo con `DEMO_SEED_ENABLED=true` en
  `docker-compose.yml` (nunca en Render). En cada arranque borra todos los datos de negocio
  salvo el admin del sistema y siembra una tienda demo + su admin + un cliente con perfil de
  crédito activo + 2 productos. Ver tabla de credenciales en `docs/estado-store.md`.
- **Perfil de crédito del cliente ahora incluye su nombre y email.** `CreditProfileResource`
  agrega `clientFullName`/`clientEmail`, resueltos vía el ACL hacia IAM
  (`ExternalIamService.fetchUserFullNameById`/`fetchUserEmailById`). Ver `docs/estado-credit.md`.
- **Migraciones V1–V5 probadas contra PostgreSQL real.** Vía `docker compose up --build`
  (`docker-compose.yml`): Flyway aplicó las 5 migraciones contra el contenedor `postgres:16-alpine`
  sin errores, Hibernate validó el esquema (`ddl-auto=validate`) y la app arrancó con
  `/actuator/health` → `UP`. También confirmó que el contenedor `redis` responde (`PONG`) y que
  la app no tira errores de conexión contra él.
- Idioma: clases en inglés, tablas generadas por la naming strategy.
- Esquema en prod: Flyway (ver `docs/estado-credit.md` → Flyway, y las migraciones V1-V5).
- Seguridad configurada en IAM (ya no aparece la contraseña autogenerada de Spring).
- `references/` ya no existe en el repo.
- Validar tienda al vincular usuario (IAM ↔ Store) y FK `user_stores.store_id → stores.id`
  (en V2).
- Las 6 decisiones de Credit Management (ver `docs/estado-credit.md`).
- Rutas de docs corregidas (`docs/guia-arquitectura-por-capas-ddd.md`, `docs/modelo-bd.puml`).
- **"Pago íntegro" (US-05/US-10):** un pago cubre cuotas de una sola venta; el cliente no manda
  el monto, el servidor lo calcula desde las cuotas elegidas a la fecha de pago (ver las 6
  decisiones de Billing en `docs/estado-billing.md`).
- **Billing commiteado y publicado.** 3 commits agrupados por capa en `feature/billing`
  (identidad propia del usuario, sin coautoría de Claude), `merge --no-ff` a `develop`,
  y los docs de la reestructuración (`chore/restructure-context`) también mergeados a
  `develop`. Las tres ramas (`feature/billing`, `chore/restructure-context`, `develop`) están
  al día en GitHub.
- **Crédito disponible v2.** `CreditProfile.availableCredit` ahora recibe `pendingCapital`
  (de Billing, vía la nueva `BillingContextFacade`/`ExternalBillingService`) y `reservedCredit`
  (solicitudes `PENDING` del mismo perfil), en vez de la lista de ventas. Afecta venta directa
  (US-02), creación y aprobación de solicitud remota (US-08/US-12) y las dos consultas de
  `CreditProfileQueryServiceImpl`. Detalle en `docs/estado-credit.md` → "Integración con
  Billing".
- **Las solicitudes pendientes ahora reservan crédito.** Resuelto como parte del punto
  anterior: `reservedCredit` suma el `totalAmount` de las solicitudes `PENDING` del perfil
  (excluyendo la propia solicitud al re-chequear su aprobación), así que varias solicitudes
  pendientes ya no pueden juntas superar el límite.
- **El perfil `test` ya no usa el `.env`.** `springdotenv.enabled=false` en
  `application-test.properties` — verificado con el `.env` real del equipo (que sí tiene
  `CLOUDINARY_URL`) sin que se filtre a los tests.
- **Quién registra clientes.** El Admin Tienda registra a sus propios clientes en persona:
  `POST /api/v1/users` ahora acepta `STORE_ADMIN` cuando el rol creado es `CLIENT` (nunca
  `STORE_ADMIN` ni `SYSTEM_ADMIN`), vía el nuevo `IamAuthorization.canCreateUserWithRole`. El
  resto del flujo (abrir el perfil de crédito, registrar la primera venta, elegibilidad para
  solicitudes remotas) ya funcionaba así — ver `docs/estado-iam.md`.
- **`feature/credit-available-v2`, `bugfix/test-profile-dotenv-leak` y
  `feature/store-admin-registers-clients` commiteadas, mergeadas (`--no-ff`) a `develop` y
  pusheadas.** Las cuatro ramas (más `develop`) están al día en GitHub.
- **Catálogo visible para cualquier cliente.** `canViewCatalog` ya pregunta a Credit Management
  (`hasActiveProfile`, nuevo ACL Store → Credit) si el `CLIENT` tiene un perfil activo en esa
  tienda, en vez de dejarlo ver el catálogo de cualquiera. Ver "Aislamiento multi-tenant" en
  `docs/estado-store.md`.
- **Caché Redis del catálogo activo por tienda.** `spring-boot-starter-data-redis` +
  `spring-boot-starter-cache`; `@Cacheable` en `GetActiveProductsByStoreIdQuery` con
  invalidación por evento en `ProductCommandServiceImpl` + TTL de respaldo de 10 min. Tolerante
  a Redis caído (`CatalogCacheErrorHandler`). Ver "Redis" en `docs/estado-store.md`.
- **`feature/catalog-visibility-by-credit-profile` commiteada (2 commits), mergeada (`--no-ff`)
  a `develop` y pusheada.** Las seis ramas (más `develop`) están al día en GitHub.
- **`feature/audit` commiteada (5 commits agrupados por capa), mergeada (`--no-ff`) a
  `develop` y pusheada.** Cierra los 5 BCs del enunciado (US-16).
- **Tests de integración y API de Audit y Billing.** 6 clases nuevas, 37 tests en verde
  (suite total: 126/126). Audit tiene ahora `OperationLogRepositoryImplTest` (`@DataJpaTest` +
  `@Import(JpaAuditingConfiguration.class)` contra H2 con Flyway, cubre la `Specification`
  dinámica con cada combinación de filtros y el orden DESC) y `OperationLogsControllerTest`
  (`@WebMvcTest` con mapeo de filtros al query, `SYSTEM_ADMIN` → 200, `STORE_ADMIN` → 403,
  anónimo → 401). Billing tiene `PaymentCommandServiceImplTest` (Mockito del servicio US-05/
  US-10: 5 ramas de fallo + ruta feliz `PAID_ON_TIME` + `PAID_LATE` + rollback) y
  `@WebMvcTest` para los 3 controllers (`PaymentsControllerTest`, `InstallmentsControllerTest`,
  `AccountStatementsControllerTest`). Detalles finos de Spring Boot 4.x que hubo que descubrir:
  los test slices se movieron a `org.springframework.boot.{data.jpa,jdbc,webmvc}.test.autoconfigure`,
  `@MockitoBean(name = "creditAuthorization")` es obligatorio para que el SpEL
  `@creditAuthorization.canAccessProfile(..)` resuelva la bean, y los POST requieren
  `.with(csrf())` porque el filter chain por defecto del slice trae CSRF activo.
- **Endpoint admin para disparar los jobs de Billing manualmente.** `BillingScheduler` ahora
  delega en el nuevo `BillingJobsCommandService` (`runOverdueSweep`, `runAccountStatementGeneration`),
  compartido con `AdminBillingJobsController` (`POST /api/v1/admin/billing/jobs/overdue-sweep` y
  `/account-statements`, ambos con `asOf` opcional (default hoy) y `@PreAuthorize("hasRole('SYSTEM_ADMIN')")`).
  Resuelve "Account statements sin probar end-to-end" y permite forzar el sweep y la generación de
  estados de cuenta desde curl/demo sin esperar al cron ni tocar la BD a mano. Tests: Mockito de
  `BillingJobsCommandServiceImplTest` (delegación, catch de excepciones, conteo de generado/
  skipped/failed) y `@WebMvcTest` de `AdminBillingJobsControllerTest` (`SYSTEM_ADMIN` → 200,
  `STORE_ADMIN` → 403, anónimo → 401). Rama `feature/billing-admin-jobs`.
- **Tests de IAM y de Store Management.** 10 clases nuevas (68 tests) en la rama
  `feature/iam-store-tests`: ver "Tests propios" en `docs/estado-iam.md` y
  `docs/estado-store.md` para el detalle por capa. De paso se encontró y corrigió un bug real
  en los propios tests: `ProductRepositoryImplTest` y `UserRepositoryImplTest` insertaban filas
  con un `store_id` literal (10L/20L) sin persistir nunca esa `Store`, y la FK real de la
  migración V2 (`FK_PRODUCTS_STORE`, `FK_USER_STORES_STORE`) los rechazaba — se corrigió
  persistiendo una `Store` real primero y usando su id generado.

- **`sign-in` y `GET /users/me` ya devuelven el nombre de tienda, no solo el id.** Pedido del
  equipo de frontend (un `STORE_ADMIN` no podía mostrar el nombre de su tienda en el selector del
  topbar, solo veía `Tienda #7`). `AuthenticatedUserResource`/`UserResource` cambian
  `storeIds: [Long]` → `stores: [{ id, tradeName }]`; el `tradeName` se resuelve cruzando a Store
  Management con `ExternalStoreService` (ACL de IAM que ya existía para US-13, se le agregó
  `fetchStoreTradeNameById`) → `StoreManagementContextFacade.fetchStoreTradeNameById` (nuevo en
  el facade). Afecta también `GET /users`, `GET /users/{id}` y las respuestas de `POST /users`,
  `PUT /users/{id}`, `PATCH /users/{id}/status`, `POST`/`DELETE /users/{id}/stores[/{storeId}]`,
  que comparten `UserResource`. 212/212 tests en verde. Rama
  `feature/store-trade-name-in-user-stores`, mergeada (`--no-ff`) a `develop`. Desbloquea el
  pendiente #9 del lado del frontend (guardar el nombre en `auth.store.ts` y pintarlo en el
  topbar).

- **`CreditProfileResource` ya devuelve `storeName` junto a `storeId`.** Pedido de la app móvil
  del cliente (`CLIENT`): mostraba literalmente "Tienda 117" en "Mi cuenta" y en pago, sin forma
  de saber el nombre comercial. Se agregó `storeName` al resource/assembler (no se tocó
  `clientFullName`/`clientEmail`, que ya venían bien) y se resuelve con el mismo patrón: Credit
  Management ya tenía su propio `ExternalStoreService` (bean `creditManagementExternalStoreService`,
  homónimo del de IAM) para validar tienda/moneda, se le agregó `fetchStoreTradeNameById` →
  `StoreManagementContextFacade.fetchStoreTradeNameById` (mismo método del facade que ya se
  agregó para IAM arriba). Afecta `GET /credit-profiles/me`, `GET /credit-profiles/{id}`,
  `PUT /credit-profiles/{id}`, `PATCH /credit-profiles/{id}/status`,
  `GET /stores/{storeId}/credit-profiles` y `POST /stores/{storeId}/credit-profiles`, que
  comparten `CreditProfileResourceFromEntityAssembler`. Sin tests previos de estos dos
  controllers (`CreditProfilesController`/`StoreCreditProfilesController`) que rompiera; suite
  completa 212/212 en verde. Rama `feature/credit-profile-store-trade-name`, mergeada
  (`--no-ff`) a `develop`. Desbloquea el pendiente #5 del lado de la app móvil.

## Siguiente

Los 5 bounded contexts del enunciado están construidos, y la infraestructura de deploy
(`Dockerfile`, `docker-compose.yml`, CI) también. Supabase y Upstash ya están creados. Falta
solo lo externo a cargo del equipo (ver "Deploy a prod" arriba): crear el Web Service en Render
con las env vars y agregar el Deploy Hook como secret en GitHub.

**Release en curso (esta rama):** `master` todavía no tenía nada de lo construido desde
`v1.0.0` (seed de demo completo, fix de autorización de estados de cuenta, jobs de Billing
disparados por el seed, hard-delete de usuario, `storeName`/`tradeName` expuestos a los dos
frontends). Este release los trae todos de una vez. Como parte del mismo release se activa
manualmente `DEMO_SEED_ENABLED=true` en Render **una sola vez** para sembrar los datos de demo
en Supabase (equipo confirmó que Supabase no tenía datos reales que proteger), y se desactiva
de nuevo inmediatamente después de confirmar en los logs de Render que corrió — dejarla
encendida borraría todo en cada restart/cold-start futuro.
