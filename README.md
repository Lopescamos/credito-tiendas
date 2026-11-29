# CreditoTiendasDB — Backend

API REST multi-tenant para control de cuenta corriente (crédito fiado) en pequeños comercios.
Trabajo final de SI642 Finanzas e Ingeniería Económica, UPC, ciclo 2026-20, NRC 7691, Grupo 4.

## Stack

- Java 21, Spring Boot 4.1.1, Maven
- PostgreSQL (Supabase en producción) / H2 en memoria (dev y test)
- Flyway para migraciones, Redis (Upstash en producción) para caché de catálogo
- Deploy: Render (API) + Vercel (frontend) + Supabase (BD) + Cloudinary (imágenes)

## Arquitectura

El backend está organizado en bounded contexts (DDD por capas: `domain` → `infrastructure` →
`application` → `interfaces/rest`):

1. **IAM** — usuarios, roles, vínculo usuario-tienda.
2. **Store Management** — tiendas, catálogo de productos/servicios.
3. **Credit Management** (dominio core) — perfiles de crédito, ventas y solicitudes a crédito.
4. **Billing** — cronogramas de cuota, mora, pagos, estados de cuenta.
5. **Audit** (transversal) — bitácora de operaciones vía Spring AOP.

Documentación completa en `docs/`: `docs/guia-arquitectura-por-capas-ddd.md` (convenciones),
`docs/modelo-bd.puml` (esquema de BD), `docs/user-stories.md` (historias y criterios de
aceptación), y un `docs/estado-<bc>.md` por bounded context con el detalle de lo implementado.
`docs/pendientes.md` mantiene las decisiones y tareas abiertas.

## Correr localmente

### Opción 1: Docker Compose (recomendado, levanta todo el stack)

```bash
cp .env.example .env   # completar JWT_SECRET, ADMIN_EMAIL, ADMIN_PASSWORD, etc.
docker compose up --build
```

Levanta Postgres + Redis + la app contenedorizada. La API queda en `http://localhost:8080`.

### Opción 2: Perfil dev con H2 en memoria (sin Docker)

Requiere JDK 21 y Maven.

```bash
cp .env.example .env   # completar JWT_SECRET, ADMIN_EMAIL, ADMIN_PASSWORD
./mvnw spring-boot:run
```

Usa H2 en memoria (no necesita Postgres local). Redis es opcional en dev: si no hay uno
corriendo, la app arranca igual y el catálogo simplemente no cachea (ver
`docs/estado-store.md` → "Redis").

- Swagger / OpenAPI: `http://localhost:8080/swagger-ui.html`
- Consola H2: `http://localhost:8080/h2-console`
- Healthcheck: `http://localhost:8080/actuator/health`

### Tests

```bash
./mvnw verify
```

Perfil `test`: H2 en memoria con valores fijos, no lee `.env`.

## Variables de entorno

Ver `.env.example` para la plantilla completa (dev/local). En producción (Render) se configuran
como variables de entorno del servicio, no desde archivo — detalle de cuáles en
`docs/pendientes.md` → "Deploy a prod".

## Deploy

CI/CD vía GitHub Actions (`.github/workflows/ci-cd.yml`): build + test en cada push/PR a
`develop`/`master`; en push a `master`, si el build pasa, dispara un deploy en Render vía
Deploy Hook. El estado de las piezas de infraestructura (Supabase, Upstash, Web Service en
Render, secret del Deploy Hook) se mantiene en `docs/pendientes.md`.

## Licencia

MIT — ver [`LICENSE`](LICENSE).
