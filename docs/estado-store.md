# Estado — Store Management

Terminado. Commiteado en `feature/store-management`, mergeado y publicado en `develop`.

## Tablas (V2)
`stores` (Tienda), `currencies` (Moneda), `measurement_units` (Unidad_Medida), `products`
(Producto_Servicio). Migración: `V2__create_store_management_tables.sql`.

## Modelo
- `Store`: RUC (VO `Ruc`, 11 dígitos, único, no editable), razón social, nombre comercial,
  dirección, teléfono y si está activa.
- `Product`: `storeId`, nombre, descripción, tipo (`ProductTypes` PRODUCT/SERVICE), proveedor,
  marca, `measurementUnitId` opcional, `imageUrl`, precio contado y crédito (`BigDecimal`, 2
  decimales) y si está activo. Sin stock; no se borra, se desactiva.
- `Currency` y `MeasurementUnit`: catálogos sin API de escritura.
- Los aggregates se referencian por id (sin relaciones JPA); las FKs reales están en V2.

## Endpoints
- `POST|GET /api/v1/stores`, `PUT /api/v1/stores/{id}`, `PATCH /api/v1/stores/{id}/status` —
  solo `SYSTEM_ADMIN` (US-13)
- `GET /api/v1/stores/{id}` — cualquier usuario autenticado
- `POST /api/v1/stores/{storeId}/products` — `STORE_ADMIN` vinculado a esa tienda
- `GET /api/v1/stores/{storeId}/products` — su `STORE_ADMIN` ve todo; `CLIENT` solo activos
  (US-08)
- `GET|PUT /api/v1/products/{id}`, `PATCH /api/v1/products/{id}/status`,
  `POST /api/v1/products/{id}/image` (multipart `file`) — `STORE_ADMIN` de la tienda dueña
- `GET /api/v1/currencies`, `GET /api/v1/measurement-units` — cualquier usuario autenticado

## Reglas de negocio
- RUC único (409).
- Una tienda desactivada no recibe productos nuevos ni usuarios vinculados (422).
- La unidad indicada debe existir (404).
- Precios > 0 con máximo 2 decimales y 10 enteros.
- Imagen JPEG/PNG/WebP de hasta 5 MB (más grande → 413).

## Aislamiento multi-tenant
El bean `storeAuthorization` (`storemanagement/infrastructure/security/StoreAuthorization`) se
usa en `@PreAuthorize` (`canManageStore`, `canManageProduct`, `canViewCatalog`) y pregunta a IAM
vía `ExternalIamService`. Un producto de otra tienda responde 403 (no 404) para no revelar ids
ajenos.

`canViewCatalog` ya no deja ver el catálogo de cualquier tienda a cualquier `CLIENT`: además de
`canManageStore`, pregunta a Credit Management (`ExternalCreditService`, bean
`storeManagementExternalCreditService` por el nombre homónimo en Billing) si el cliente tiene
un `Perfil_Credito_Cliente` **activo** en esa tienda. Dependencia Store → Credit nueva (antes
solo existía Credit → Store); aceptada como el mismo patrón de ciclo de ACL que IAM ↔ Store y
Credit ↔ Billing — ver `docs/estado-credit.md`.

## Redis (caché del catálogo activo por tienda)
- `GetActiveProductsByStoreIdQuery` (lo que ve un `CLIENT` en `GET /stores/{storeId}/products`,
  US-08) está cacheado con `@Cacheable(cacheNames = "active-products-by-store", key = "#query.storeId()")`
  en `ProductQueryServiceImpl`. La vista completa de `STORE_ADMIN` (`GetAllProductsByStoreIdQuery`)
  no se cachea.
- `ProductCommandServiceImpl` invalida (`cacheManager.getCache(...).evict(storeId)`) al crear un
  producto, al editarlo, al cambiar su estado y al subirle imagen — las cuatro rutas pasan por
  `updateProduct`/`handle(CreateProductCommand)`. TTL de respaldo de 10 min
  (`spring.cache.redis.time-to-live`) por si algo se escapa.
- `CatalogCacheNames`, `CachingConfiguration` y `CatalogCacheErrorHandler` en
  `storemanagement/infrastructure/caching/`:
  - `CachingConfiguration` (`@EnableCaching`) serializa los valores como JSON
    (`GenericJackson2JsonRedisSerializer`) en vez de serialización Java, así los aggregates de
    dominio no necesitan implementar `Serializable` solo por esto.
  - `CatalogCacheErrorHandler` registra el fallo como warning y sigue sin cachear si Redis está
    caído o mal configurado — un catálogo sin caché sigue respondiendo bien, nunca debe tumbar
    el request. Por lo mismo, `management.health.redis.enabled=false`: un Redis caído no debe
    marcar `/actuator/health` (el health check de Render) como DOWN.
- Dependencias nuevas: `spring-boot-starter-data-redis` + `spring-boot-starter-cache` (Spring
  Boot 4 las modularizó por separado; `RedisCacheManagerBuilderCustomizer` vive en
  `org.springframework.boot.cache.autoconfigure`, no en el paquete de `data-redis`).
- Variables de entorno: `REDIS_HOST` (default `localhost`), `REDIS_PORT` (default `6379`),
  `REDIS_PASSWORD` (default vacío), `REDIS_SSL_ENABLED` (default `false`). En local, el
  `docker-compose.yml` levanta un contenedor `redis` sin TLS (`REDIS_SSL_ENABLED=false`). En
  producción, proveedor elegido: **Upstash** (exige TLS) — hay que setear `REDIS_HOST`,
  `REDIS_PORT`, `REDIS_PASSWORD` y `REDIS_SSL_ENABLED=true` en Render con los datos de Upstash
  (ver `docs/pendientes.md`). En el perfil `test`, `spring.cache.type=none` — los tests nunca
  dependen de un Redis real.

## Cloudinary
- El puerto `FileStorageService` (+ `FileStorageException`) está en
  `application/internal/outboundservices` y la implementación plana en
  `infrastructure/filestorage/` (`CloudinarySettings`, `CloudinaryStorageService`), según la
  sección 4.3 de la guía.
- Cada producto tiene un nombre fijo (`creditotiendas/products/product-{id}`), así que una
  imagen nueva reemplaza a la anterior.
- Con `CLOUDINARY_URL` vacío la app arranca igual y solo falla la subida.

## Seeding
`storeManagementApplicationReadyEventHandler`: PEN/USD y 10 unidades; inserta solo los
faltantes.

### Datos de demo en Docker local
`DemoDataApplicationReadyEventHandler` (`shared/application/internal/eventhandlers`), activo
solo con `DEMO_SEED_ENABLED=true` (puesto en `docker-compose.yml`, nunca en Render salvo una
siembra manual puntual contra Supabase — ver `docs/pendientes.md`). En cada arranque borra
todos los datos de negocio existentes —stores, products, users salvo el system admin, credit
profiles, sales, billing, audit— y siembra **10 tiendas, 4 store admins** (2-3 tiendas cada
uno) **y 40 clientes** (4 por tienda, todos con password `Demo1234`), con productos variados y
al menos 3 operaciones de crédito reales por cliente en 4 patrones de uso distintos (incluyendo
clientes al límite de su crédito y en mora), más los jobs de Billing disparados al final para
que `late_fees`/`account_statements` tampoco queden vacíos. Corre después de los seeders de
roles/monedas (`@Order(1)`, `@Order(2)`, `@Order(3)`). Detalle completo de los patrones de uso
en `docs/estado-credit.md` → "Datos de demo", y de los jobs de Billing en
`docs/estado-billing.md` → "Consumido por el seed de demo".

## ACL para otros BCs
`StoreManagementContextFacade` → `existsStoreById`, `isStoreActive`, `existsCurrencyById`,
`fetchAvailableProductCreditPrice` (esta última para Credit), `fetchStoreTradeNameById` (para
IAM, vía `ExternalStoreService` — resuelve el `tradeName` en `sign-in` y
`GET /users/me`; ver `docs/estado-iam.md`).

## Verificación
A mano con curl (RUC duplicado/inválido, tienda inexistente/desactivada al vincular, 403 entre
tiendas, catálogo de cliente solo activos, imagen 400/413); `contextLoads` en verde con V1 + V2.

## Tests propios
Rama `feature/iam-store-tests`. `StoreCommandServiceImplTest` y `ProductCommandServiceImplTest`
(Mockito: RUC duplicado, happy path, tienda inexistente/desactivada, unidad de medida inexistente,
fallo de Cloudinary, y la invalidación de `active-products-by-store` en cada ruta mutante).
`StoreRepositoryImplTest` y `ProductRepositoryImplTest` (`@DataJpaTest` contra H2 con Flyway:
unicidad de RUC, round-trip de `active`, las dos queries por tienda ordenadas por nombre y el
aislamiento entre tiendas); `ProductRepositoryImplTest` persiste `Store` reales con
`StoreRepositoryImpl` antes de crear productos, porque `products.store_id` tiene FK real (V2).
`StoresControllerTest` y `StoreProductsControllerTest` (`@WebMvcTest`: el guard `SYSTEM_ADMIN` de
`/stores`, los tres gates de `storeAuthorization` —`canManageStore`, `canViewCatalog`— y la
diferencia de respuesta STORE_ADMIN (todo) vs. CLIENT (solo activos) en el catálogo).
