# Contrato de API — CreditoTiendasDB

Referencia consolidada de todos los endpoints del backend, para el equipo de frontend. Cubre
los 5 bounded contexts: IAM, Store Management, Credit Management, Billing y Audit.

## General

- **Base URL:** `/api/v1/...` en todos los endpoints.
- **Auth:** JWT bearer. Se obtiene con `POST /api/v1/authentication/sign-in` (único endpoint
  público). Header: `Authorization: Bearer <token>`. El token trae `sub` = email, y los claims
  `userId` y `role`. Stateless, sin CSRF.
- **Roles:** `SYSTEM_ADMIN` (da de alta tiendas y admins de tienda, gestiona todo globalmente,
  es el único que ve `operation-logs` y dispara los jobs admin de Billing), `STORE_ADMIN` (gestiona
  su(s) propia(s) tienda(s): catálogo, clientes/perfiles de crédito, ventas, solicitudes, pagos;
  puede registrar clientes `CLIENT` en persona), `CLIENT` (ve su(s) propio(s) perfil(es) de
  crédito, cuadro de pagos, catálogo de las tiendas donde tiene perfil activo, y puede mandar
  solicitudes de compra remotas).
- **Multi-tenant:** casi todo lo de una tienda exige que el `STORE_ADMIN` esté activamente
  vinculado a esa tienda (`@storeAuthorization`/`@creditAuthorization` SpEL en cada controller);
  un `CLIENT` solo accede a sus propios perfiles/ventas/pagos.
- **Errores — forma estándar (`ErrorResource`):**
  ```json
  { "code": "STRING", "message": "STRING (localizado si existe traducción)", "details": "STRING | null" }
  ```
  Mapeo código → status HTTP (`ErrorResponseAssembler`):
  | Código | HTTP |
  |---|---|
  | `VALIDATION_ERROR` | 400 |
  | `UNAUTHORIZED` | 401 |
  | `FORBIDDEN` | 403 |
  | `*_NOT_FOUND` | 404 |
  | `*_CONFLICT` | 409 |
  | `BUSINESS_RULE_VIOLATION` | 422 |
  | cualquier otro | 500 |

---

## IAM

### Autenticación
| Método y ruta | Quién | Propósito |
|---|---|---|
| `POST /api/v1/authentication/sign-in` | público | Login, devuelve JWT |

**Request** (`SignInResource`): `{ email: string, password: string }`
**Response** (`AuthenticatedUserResource`): `{ id, email, firstName, lastName, role, stores: [{ id, tradeName }], token }`

### Usuarios
| Método y ruta | Quién | Propósito |
|---|---|---|
| `POST /api/v1/users` | `SYSTEM_ADMIN` (cualquier rol) o `STORE_ADMIN` (solo `CLIENT`) | Crear admin de tienda o cliente |
| `GET /api/v1/users` | `SYSTEM_ADMIN` | Listar todos los usuarios |
| `GET /api/v1/users/me` | cualquier autenticado | Usuario actual |
| `GET /api/v1/users/{userId}` | `SYSTEM_ADMIN` | Usuario por id |
| `PUT /api/v1/users/{userId}` | `SYSTEM_ADMIN` | Editar nombre/apellido |
| `PATCH /api/v1/users/{userId}/status` | `SYSTEM_ADMIN` | Activar/desactivar (soft-delete, bloquea login) |
| `POST /api/v1/users/{userId}/stores` | `SYSTEM_ADMIN` | Asignar una tienda a un admin de tienda |
| `DELETE /api/v1/users/{userId}/stores/{storeId}` | `SYSTEM_ADMIN` | Quitarle una tienda |
| `DELETE /api/v1/users/{userId}` | `SYSTEM_ADMIN` | Hard-delete real del usuario |

**Request** `CreateUserResource`: `{ email, firstName, lastName, password (8-72), role: "STORE_ADMIN"|"CLIENT" }`
**Request** `UpdateUserResource`: `{ firstName, lastName }`
**Request** `UpdateUserStatusResource`: `{ active: boolean }`
**Request** `AssignUserToStoreResource`: `{ storeId: Long }`
**Response** `UserResource`: `{ id, email, firstName, lastName, role, active, stores: [{ id, tradeName }] }`

`DELETE /api/v1/users/{userId}` devuelve 204 si el usuario no tiene tiendas asignadas ni
perfiles de crédito; 409 si tiene cualquiera de los dos (se bloquea, nunca se borra en cascada);
422 si es el propio sistema admin.

### Roles
| Método y ruta | Quién | Propósito |
|---|---|---|
| `GET /api/v1/roles` | `SYSTEM_ADMIN` | Catálogo de roles |

**Response** `RoleResource`: `{ id, name, description, active }`

---

## Store Management

### Tiendas
| Método y ruta | Quién | Propósito |
|---|---|---|
| `POST /api/v1/stores` | `SYSTEM_ADMIN` | Registrar tienda |
| `GET /api/v1/stores` | `SYSTEM_ADMIN` | Listar todas |
| `GET /api/v1/stores/{storeId}` | cualquier autenticado | Ver una tienda |
| `PUT /api/v1/stores/{storeId}` | `SYSTEM_ADMIN` | Editar (RUC no editable) |
| `PATCH /api/v1/stores/{storeId}/status` | `SYSTEM_ADMIN` | Activar/desactivar |

**Request** `CreateStoreResource`/`UpdateStoreResource`: `{ ruc (11 dígitos, solo create), legalName, tradeName, address, phone? }`
**Request** `UpdateStoreStatusResource`: `{ active: boolean }`
**Response** `StoreResource`: `{ id, ruc, legalName, tradeName, address, phone, active }`

### Catálogo (productos)
| Método y ruta | Quién | Propósito |
|---|---|---|
| `POST /api/v1/stores/{storeId}/products` | `STORE_ADMIN` de la tienda | Agregar producto/servicio |
| `GET /api/v1/stores/{storeId}/products` | `STORE_ADMIN` (todos) o `CLIENT` con perfil activo (solo activos) | Catálogo de la tienda |
| `GET /api/v1/products/{productId}` | `STORE_ADMIN` dueño | Producto por id |
| `PUT /api/v1/products/{productId}` | `STORE_ADMIN` dueño | Editar producto |
| `PATCH /api/v1/products/{productId}/status` | `STORE_ADMIN` dueño | Activar/desactivar |
| `POST /api/v1/products/{productId}/image` (multipart) | `STORE_ADMIN` dueño | Subir/reemplazar imagen (JPEG/PNG/WebP, ≤5MB) |

**Request** `CreateProductResource`/`UpdateProductResource`: `{ name, description?, type: "PRODUCT"|"SERVICE", supplier?, brand?, measurementUnitId?, cashPrice, creditPrice }`
**Request** `UpdateProductStatusResource`: `{ active: boolean }`
**Response** `ProductResource`: `{ id, storeId, name, description, type, supplier, brand, measurementUnitId, imageUrl, cashPrice, creditPrice, active }`

### Catálogos de solo lectura
| Método y ruta | Quién | Propósito |
|---|---|---|
| `GET /api/v1/currencies` | cualquier autenticado | Monedas (`{ id, code, name, symbol }`) |
| `GET /api/v1/measurement-units` | cualquier autenticado | Unidades de medida (`{ id, name, abbreviation }`) |

---

## Credit Management

### Perfiles de crédito (clientes de una tienda)
| Método y ruta | Quién | Propósito |
|---|---|---|
| `POST /api/v1/stores/{storeId}/credit-profiles` | `STORE_ADMIN` de la tienda | Abrir perfil de crédito para un `CLIENT` existente |
| `GET /api/v1/stores/{storeId}/credit-profiles` | `STORE_ADMIN` de la tienda | Perfiles de la tienda |
| `GET /api/v1/credit-profiles/me` | `CLIENT` autenticado | Mis perfiles (uno por tienda) |
| `GET /api/v1/credit-profiles/{creditProfileId}` | dueño del perfil o `STORE_ADMIN` de la tienda | Perfil con crédito disponible |
| `PUT /api/v1/credit-profiles/{creditProfileId}` | `STORE_ADMIN` de la tienda | Editar condiciones (ventas ya registradas mantienen su snapshot) |
| `PATCH /api/v1/credit-profiles/{creditProfileId}/status` | `STORE_ADMIN` de la tienda | Activar/desactivar |
| `GET /api/v1/credit-profiles/{creditProfileId}/purchase-request-eligibility` | dueño o `STORE_ADMIN` | Si puede mandar solicitud remota, con las reglas que falla |

**Request** `CreateCreditProfileResource`/`UpdateCreditProfileResource`:
```
{ clientEmail (solo create), interestRate (0-999.9999999, % anual), rateType: "EFFECTIVE"|"NOMINAL",
  capitalizationPeriod? (si rateType=NOMINAL), lateInterestRate, lateInterestRateType,
  currencyId, creditLimit, maxTermDays (1-3600), cutoffDay (1-28), paymentDay (1-28) }
```
**Request** `UpdateCreditProfileStatusResource`: `{ active: boolean }`
**Response** `CreditProfileResource`: `{ id, userId, clientFullName, clientEmail, storeId, storeName, interestRate, rateType, capitalizationPeriod, lateInterestRate, lateInterestRateType, currencyId, creditLimit, availableCredit, maxTermDays, cutoffDay, paymentDay, active }`
**Response** `PurchaseRequestEligibilityResource`: `{ eligible: boolean, failures: [string] }`

### Ventas a crédito
| Método y ruta | Quién | Propósito |
|---|---|---|
| `POST /api/v1/credit-profiles/{creditProfileId}/credit-sale-simulations` | `STORE_ADMIN` de la tienda | Simular venta sin guardarla |
| `POST /api/v1/credit-profiles/{creditProfileId}/credit-sales` | `STORE_ADMIN` de la tienda | Registrar venta (copia snapshot de tasas) |
| `GET /api/v1/credit-profiles/{creditProfileId}/credit-sales` | dueño o `STORE_ADMIN` | Ventas del cliente, más nuevas primero |
| `GET /api/v1/credit-sales/{creditSaleId}` | dueño de la venta o `STORE_ADMIN` | Venta con detalle y snapshot |
| `GET /api/v1/credit-sales/{creditSaleId}/payment-plan` | dueño o `STORE_ADMIN` | Plan de pagos (del snapshot, no de condiciones actuales) |

**Request** `CreditSaleRequestResource`: `{ modality: "SINGLE_PAYMENT"|"INSTALLMENTS", installmentCount (1-120), graceDays (≥0), items: [{ productId, quantity }] }`
**Response** `CreditSaleResource`: `{ id, creditProfileId, saleDate, totalAmount, modality, termDays, graceDays, installmentCount, fixedInstallment, financedCapital, interestRateSnapshot, rateTypeSnapshot, capitalizationPeriodSnapshot, lateInterestRateSnapshot, lateInterestRateTypeSnapshot, status, originPurchaseRequestId, details: [{ productId, quantity, unitPrice, subtotal }] }`
**Response** simulación: `{ sale: CreditSaleResource, paymentPlan: PaymentPlanResource }`
**Response** `PaymentPlanResource`: `{ financedCapital, fixedInstallment, totalInterest, totalToPay, installments: [{ number, dueDate, interest, capital, amount, remainingBalance }] }`

### Solicitudes de compra remotas
| Método y ruta | Quién | Propósito |
|---|---|---|
| `POST /api/v1/credit-profiles/{creditProfileId}/purchase-requests` | dueño del perfil (`CLIENT`) | Mandar solicitud (422 si no elegible) |
| `GET /api/v1/credit-profiles/{creditProfileId}/purchase-requests` | dueño o `STORE_ADMIN` | Solicitudes del cliente |
| `GET /api/v1/purchase-requests/{purchaseRequestId}` | dueño o `STORE_ADMIN` | Una solicitud (con venta generada si fue aprobada) |
| `POST /api/v1/purchase-requests/{purchaseRequestId}/approval` | `STORE_ADMIN` de la tienda | Aprobar (genera venta automáticamente) |
| `POST /api/v1/purchase-requests/{purchaseRequestId}/rejection` | `STORE_ADMIN` de la tienda | Rechazar con motivo obligatorio |
| `GET /api/v1/stores/{storeId}/purchase-requests?status=` | `STORE_ADMIN` de la tienda | Bandeja de la tienda, filtrable por `status` (`PENDING`\|`APPROVED`\|`REJECTED`) |

**Request** `CreateCreditPurchaseRequestResource`: `{ items: [{ productId, quantity }] }`
**Request** `RejectCreditPurchaseRequestResource`: `{ reason (≤300 chars) }`
**Response** `CreditPurchaseRequestResource`: `{ id, creditProfileId, requestedAt, status, rejectionReason, respondedAt, generatedSaleId, totalAmount, details: [LineItem] }`

---

## Billing

### Pagos
| Método y ruta | Quién | Propósito |
|---|---|---|
| `GET /api/v1/credit-profiles/{creditProfileId}/payment-due?installmentIds=` | dueño o `STORE_ADMIN` | Monto exigible hoy, por cuota |
| `POST /api/v1/credit-profiles/{creditProfileId}/payments` | dueño o `STORE_ADMIN` | Registrar pago (el monto lo calcula el servidor) |
| `GET /api/v1/credit-profiles/{creditProfileId}/payments` | dueño o `STORE_ADMIN` | Historial de pagos |

**Request** `RegisterPaymentResource`: `{ installmentIds: [Long], paymentDate (ISO date), paymentMethod: "CASH"|..., reference? }`
**Response** `InstallmentPaymentDueResource`: `{ installmentId, number, dueDate, daysLate, lateFee, interest, capital, total }`
**Response** `PaymentResource`: `{ id, creditProfileId, totalAmount, paymentDate, paymentMethod, reference, registeredAt, allocations: [{ installmentId, lateFeeAmount, interestAmount, capitalAmount }] }`

### Cuotas
| Método y ruta | Quién | Propósito |
|---|---|---|
| `GET /api/v1/credit-sales/{creditSaleId}/installments` | dueño o `STORE_ADMIN` | Cuotas reales de la venta con su estado |
| `GET /api/v1/stores/{storeId}/installments-due` | `STORE_ADMIN` de la tienda | Cuotas vencidas o por vencer hoy (dashboard) |

**Response** `InstallmentResource`: `{ id, creditSaleId, number, dueDate, capital, interest, fixedInstallment, remainingBalance, status, paymentDate }`

### Estados de cuenta (solo lectura — se generan por el scheduler, ver "Huecos")
| Método y ruta | Quién | Propósito |
|---|---|---|
| `GET /api/v1/credit-profiles/{creditProfileId}/account-statements` | dueño o `STORE_ADMIN` | Estados de cuenta del perfil |
| `GET /api/v1/account-statements/{accountStatementId}` | dueño o `STORE_ADMIN` del perfil | Un estado de cuenta con detalle |

**Response** `AccountStatementResource`: `{ id, creditProfileId, period, cutoffDate, previousBalance, periodPurchases, periodPayments, periodInterest, periodLateFees, finalBalance, details: [{ id, movementType, description, amount, date }] }`

### Jobs administrativos (manual trigger)
| Método y ruta | Quién | Propósito |
|---|---|---|
| `POST /api/v1/admin/billing/jobs/overdue-sweep?asOf=` | `SYSTEM_ADMIN` | Marca cuotas `PENDING` vencidas como `OVERDUE` (genera mora) |
| `POST /api/v1/admin/billing/jobs/account-statements?asOf=` | `SYSTEM_ADMIN` | Genera estados de cuenta de los perfiles cuyo día de corte coincide con `asOf` |

`asOf` es opcional (ISO date, default hoy). **Response** `OverdueSweepResultResource`: `{ asOf, installmentsMarkedOverdue }`. **Response** `AccountStatementBatchResultResource`: `{ asOf, eligibleProfiles, generated, skipped, failed }`.

---

## Audit

| Método y ruta | Quién | Propósito |
|---|---|---|
| `GET /api/v1/operation-logs?userId=&action=&entity=&from=&to=` | `SYSTEM_ADMIN` | Bitácora de operaciones, filtrable |

**Response** `OperationLogResource`: `{ id, userId, action, entity, entityId, detail, ipAddress, occurredAt }`
Sin escritura por API a propósito: solo lo llena el aspecto de auditoría internamente, nunca es editable/borrable desde fuera.

---

## Huecos conocidos / en progreso

- **`account_statements` y `late_fees` aparecen vacíos hasta que corran los jobs de Billing**
  (`POST /api/v1/admin/billing/jobs/account-statements` y `/overdue-sweep`). No se generan al
  registrar una venta ni un pago — son resultado de un job (automático a medianoche en prod, o
  disparado a mano con estos dos endpoints).
- **`GET /api/v1/users` y `GET /api/v1/users/{userId}` ya devuelven `stores: [{ id, tradeName }]`**,
  pero el frontend de System Admin todavía no lo pinta, y tampoco ofrece UI para
  `POST`/`DELETE /api/v1/users/{userId}/stores[/{storeId}]` (asignar/quitar tienda a un admin ya
  creado) — los endpoints ya funcionan, falta solo la pantalla.
- **`sign-in` y `GET /users/me` devuelven `stores: [{ id, tradeName }]` en vez de `storeIds`**
  (antes solo el id numérico). IAM resuelve el `tradeName` llamando a Store Management vía
  `ExternalStoreService` → `StoreManagementContextFacade.fetchStoreTradeNameById`.
- **`CreditProfileResource` ahora trae `storeName` junto a `storeId`** (pedido de la app móvil
  del cliente, que solo mostraba "Tienda 117"). Credit Management tiene su propio
  `ExternalStoreService` (bean `creditManagementExternalStoreService`) con el mismo método.

Ver `docs/pendientes.md` para el detalle y contexto de cada uno de estos puntos.
