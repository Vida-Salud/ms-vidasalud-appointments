# VidaSalud - Microservicio de Atenciones

Microservicio encargado de administrar el ciclo de vida de las **atenciones médicas** de la plataforma VidaSalud.

Permite crear solicitudes de atención, consultar atenciones, modificar su información y controlar las transiciones entre sus distintos estados.

## Funcionalidades

El microservicio permite:

- Crear nuevas atenciones médicas.
- Consultar todas las atenciones registradas.
- Consultar una atención por ID.
- Modificar servicio, box y fecha de una atención.
- Administrar el estado de una atención.
- Validar transiciones de estado.
- Validar que las atenciones sean programadas para fechas futuras.
- Persistir la información en Oracle Database.
- Publicar comandos en RabbitMQ (correos, tickets de admisión, fichas) en cada cambio de estado.
- Publicar los hechos (creación y cambios de estado) en Kafka, tópico `appointments.events`.

## Tecnologías

- Java 21
- Spring Boot 4.0.8
- Spring Web MVC
- Spring Data JPA
- Spring Security
- OAuth2 Resource Server
- Microsoft Entra ID / Azure AD
- Jakarta Validation
- Oracle Database
- Spring AMQP (RabbitMQ)
- Spring for Apache Kafka
- Spring Boot Actuator
- Maven
- Docker

> La imagen Docker utiliza Eclipse Temurin JDK/JRE 21.

## Arquitectura

```text
Controller
    │
    ▼
Service
    │
    ▼
Repository
    │
    ▼
Oracle Database
```

Estructura principal:

```text
src/main/java/cl/duoc/ms_vidasalud_appointments/
├── config/          SecurityConfig, TraceIdFilter (X-Trace-Id), RelojConfig
├── controller/      AtencionController, ManejadorErrores (problem+json)
├── dto/             Requests y respuesta de la API
├── exception/       Errores de negocio → 400 / 404 / 409
├── messaging/       Publicación en RabbitMQ (NotificacionListener, RabbitPublicadorComandos)
│   └── kafka/       Publicación en Kafka (EventosAtencionListener, KafkaPublicadorEventos)
├── model/           Atencion, EstadoAtencion
├── repository/      AtencionRepository
├── security/        Usuario y UsuarioActual (datos del JWT)
└── service/         AtencionService, AtencionServiceImpl (máquina de estados)
```

## Puerto

El servicio se ejecuta por defecto en:

```text
8081
```

Base URL:

```text
http://localhost:8081
```

## Estados de una atención

Las atenciones utilizan los siguientes estados:

```text
SOLICITADA
CONFIRMADA
EN_ESPERA
EN_ATENCION
CERRADA
CANCELADA
```

Las transiciones permitidas son:

```text
SOLICITADA
 ├── CONFIRMADA
 └── CANCELADA

CONFIRMADA
 ├── EN_ESPERA
 └── CANCELADA

EN_ESPERA
 ├── EN_ATENCION
 └── CANCELADA

EN_ATENCION
 └── CERRADA

CERRADA
 └── Estado final

CANCELADA
 └── Estado final
```

Las atenciones solamente pueden modificar sus datos mientras se encuentren en:

```text
SOLICITADA
CONFIRMADA
EN_ESPERA
```

## Seguridad

Todos los endpoints requieren autenticación mediante JWT de Microsoft Entra ID (salvo `/actuator/health/**`).

```http
Authorization: Bearer <access_token>
```

Además del BFF, el propio servicio valida los roles (`@PreAuthorize`):

| Operación | Roles |
|---|---|
| Listar, consultar y crear | Admin, Operador, Cliente |
| Modificar y cambiar estado | Admin, Operador |

Un **Cliente** solo ve sus propias atenciones (las demás responden 404) y, al crear, el paciente se toma de su token.

## Variables de entorno

| Variable | Descripción | Valor local por defecto |
|---|---|---|
| `AZURE_TENANT_ID` | Tenant de Microsoft Entra ID | Configuración local |
| `AZURE_CLIENT_ID` | Client ID de la API | Configuración local |
| `AZURE_APP_ID_URI` | Identificador de la API | `api://<client-id>` |
| `DB_HOST` | Host Oracle | `localhost` |
| `DB_PORT` | Puerto Oracle | `1521` |
| `DB_SERVICE` | Oracle Service Name | `XEPDB1` |
| `DB_USERNAME` | Usuario Oracle | `vidasalud` |
| `DB_PASSWORD` | Contraseña Oracle | Configuración local |
| `RABBITMQ_ADDRESSES` | Nodos del clúster RabbitMQ | `localhost:5672,localhost:5673` |
| `RABBITMQ_USER` | Usuario RabbitMQ | `vidasalud` |
| `RABBITMQ_PASS` | Contraseña RabbitMQ | Configuración local |
| `KAFKA_BOOTSTRAP_SERVERS` | Brokers Kafka | `localhost:9092,localhost:9093,localhost:9094` |
| `KAFKA_HABILITADO` | `false`: no publica en Kafka | `true` |

Para correr desde el IDE, las variables se pueden dejar en un archivo `.env` (no se versiona).

## API

Base (la versión va en la URI; contrato completo en `infra/docs/api-v1.md`):

```text
/api/v1/appointments
```

Los errores responden `application/problem+json`: 400 dato inválido, 401 sin token, 403 rol insuficiente,
404 no existe, 409 regla de negocio (transición inválida o atención no editable).

### Crear atención

```http
POST /api/v1/appointments
```

Ejemplo:

```json
{
  "paciente": "Juan Pérez",
  "servicio": "Medicina General",
  "box": "Box 01",
  "fechaHora": "2026-09-25T10:30:00"
}
```

El box es opcional al momento de solicitar una atención.

La fecha y hora deben corresponder a una fecha futura.

### Listar atenciones

```http
GET /api/v1/appointments?status=&from=&to=
```

Filtros opcionales: `status` (estado) y `from` / `to` (fechas `YYYY-MM-DD`, ambas inclusive).

### Obtener atención

```http
GET /api/v1/appointments/{id}
```

### Actualizar atención

```http
PUT /api/v1/appointments/{id}
```

Ejemplo:

```json
{
  "servicio": "Medicina General",
  "box": "Box 02",
  "fechaHora": "2026-09-25T11:30:00"
}
```

### Cambiar estado

```http
PUT /api/v1/appointments/{id}/status
```

Ejemplo:

```json
{
  "status": "CONFIRMADA"
}
```

El servicio validará que la transición desde el estado actual sea válida.

## Ejecución local

### Windows

```bash
mvnw.cmd spring-boot:run
```

### Linux / macOS

```bash
./mvnw spring-boot:run
```

También puede ejecutarse con Maven instalado:

```bash
mvn spring-boot:run
```

## Compilar

```bash
./mvnw clean package
```

El JAR resultante se genera en:

```text
target/
```

## Docker

Construir:

```bash
docker build -t vidasalud-appointments .
```

Ejecutar:

```bash
docker run -p 8081:8081 --env-file .env vidasalud-appointments
```

Para levantarlo junto al resto del sistema: `infra/apps` (`docker compose up -d --build appointments`).

## Base de datos

Se utiliza Oracle Database mediante Spring Data JPA.

Hibernate se encuentra configurado actualmente con:

```yaml
ddl-auto: update
```

La entidad principal es:

```text
Atencion
```

La aplicación registra información como:

```text
Paciente
Servicio
Box
Fecha y hora
Estado
Fecha de creación
Id del paciente (oid del token, para el aislamiento de clientes)
```

## Integración

El flujo normal dentro de VidaSalud es:

```text
Frontend
   │
   ▼
BFF
   │
   ▼
ms-vidasalud-appointments ──► Oracle Database
   │
   ├──► RabbitMQ (comandos para ms-vidasalud-notify)
   └──► Kafka appointments.events (hechos para report y audit)
```

El BFF reenvía `/api/v1/appointments` con la misma ruta, junto con el token del usuario, el `X-Trace-Id` y la
IP del cliente en `X-Forwarded-For`. Los comandos de RabbitMQ están en `infra/docs/mensajes-v1.md`.

## Proyecto VidaSalud

Este microservicio forma parte de la arquitectura distribuida de VidaSalud y concentra la lógica de negocio relacionada con el proceso y ciclo de vida de las atenciones médicas.

## Eventos en Kafka (EP5)

Además de los comandos de RabbitMQ (sin cambios), cada cambio de estado confirmado se publica en el tópico
`appointments.events` (clave = id de la atención, JSON sin cabeceras de tipo de Spring). Cada record lleva
además los headers `eventId`, `eventType`, `eventVersion`, `correlationId`, `traceId`, `source` y `contentType`.
Lo consumen ms-vidasalud-report
(KPIs) y ms-vidasalud-audit (timeline). El evento lleva quién (`actor`) y desde dónde (`origen`), pero no el nombre
del paciente. Contrato: `infra/docs/eventos-v1.md`.

| Variable | Valor por defecto | Uso |
| --- | --- | --- |
| `KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092,localhost:9093,localhost:9094` | Brokers del clúster (`infra/kafka`) |
| `KAFKA_HABILITADO` | `true` | `false`: no publica en Kafka (despliegues sin clúster) |

Si Kafka está caído, la petición responde igual (espera como máximo `max.block.ms` = 2 s) y el error queda en el log.

El límite es menor que el read-timeout de 5 s del BFF: así el productor se rinde antes y el BFF no informa
"servicio no disponible" por un cambio que sí quedó guardado.

Configuración del productor: `acks=all` (el broker confirma cuando el evento está en al menos
`min.insync.replicas=2` réplicas) y `enable.idempotence=true` (los reintentos no duplican ni desordenan).

**Retención:** una vez publicado, el evento queda en `appointments.events` durante **7 días**
(`retention.ms=604800000`), aunque report y audit ya lo hayan leído: leer un evento no lo borra. Pasados los 7 días
Kafka lo elimina. Detalle en "Retención" de `infra/docs/kafka-diseno.md`.
