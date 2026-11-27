# Backend Java - Inventorio Dotaciones Zambrano

Backend de inventario en **Java 17 + Spring Boot 3**, con API y frontend en un
solo despliegue.

## Cifrado del tráfico de la API

ZInventory usa el envelope global v4 de EncryptService, sin llaves por servicio,
alcances web/B2B ni clave ADMIN. Todas las respuestas de API con body se cifran
con la llave global y quedan descifrables desde Postman mediante EncryptService.
El navegador usa `POST /crypto/decrypt`; el backend solo permite abrir sobres
emitidos a esa misma sesión (permiso de un solo uso por 120 segundos) o a una
solicitud autenticada por TokenService. El secreto global nunca se envía al navegador.

No se necesita configurar un token de EncryptService.

ZInventory consume EncryptService por su URL pública de Cloudflare (`https://encryptservice.dotacioneszambrano.com`). Los endpoints globales de cifrado y descifrado no requieren tokens ni headers criptográficos; toda la entrada va en `data`. El cliente falla rápido si EncryptService no responde: 3 segundos para conectar y 8 segundos para recibir la respuesta.

`data` contiene una cadena Base64 con la versión v4, contexto `GLOB`, key ID,
llave AES envuelta cuando corresponde, IV y ciphertext con tag GCM. El IV nunca
se manda como propiedad separada.

## Probar EncryptService desde Postman

Configura estas variables de entorno en Postman:

- `encrypt_url`: `https://encryptservice.dotacioneszambrano.com`

Para cifrar datos como el servicio ZInventory, crea una petición `POST {{encrypt_url}}/api/crypto/encrypt`:

El único header requerido es `Content-Type: application/json`.

Envía este body raw JSON para cifrar con la llave AES global:

```json
{
  "data": {
    "mensaje": "prueba desde Postman",
    "cantidad": 12
  }
}
```

La respuesta tiene `data` como una cadena cifrada AES-GCM v4:

```json
{ "data": "<sobre Base64 cifrado>" }
```

Para descifrarla, llama `POST {{encrypt_url}}/api/crypto/decrypt` con el ciphertext íntegro en el body:

```json
{ "data": "<pega aquí el valor data devuelto por encrypt>" }
```

La respuesta será `{ "data": { "mensaje": "prueba desde Postman", "cantidad": 12 } }`.

## Descifrar respuestas autenticadas de ZInventory desde Postman

Las respuestas a solicitudes autenticadas usan la llave global. En Postman,
copia su valor `data` y envíalo en `POST {{encrypt_url}}/api/crypto/decrypt`
con body
`{ "data": "<ciphertext de ZInventory>" }`. Así obtendrás el JSON original.
Las respuestas de login, recuperación y restablecimiento también usan el sobre
global; el permiso de sesión permite al navegador descifrarlas sin exponer
credenciales criptográficas.

## Requisitos

- Java 17+
- Maven 3.9+
- MySQL 8.x accesible con el esquema de inventario
- Stored procedure `InformationGeneral(categoria, genero, producto, talla, estilo)` creado en MySQL

## Estructura

```
backend-java/
├── pom.xml
└── src/main/
    ├── java/com/dotacioneszambrano/inventorio/
    │   ├── InventorioApplication.java
    │   ├── config/       (DataSource, propiedades, beans)
    │   ├── controller/   (API de auth, productos, stock, catálogos, reportes y voz)
    │   ├── entity/        (entidades persistentes de MySQL)
    │   ├── repository/   (consultas y operaciones de persistencia)
    │   ├── security/     (TokenService Bearer, filtro de autenticación y permisos)
    │   ├── service/      (lógica de negocio)
    │   ├── dto/          (records para request/response)
    │   ├── voiceassistant/ (asistente de voz y acciones permitidas)
    │   └── exception/    (ApiException + @RestControllerAdvice)
    ├── resources/
    │   ├── application.yml
    │   └── templates/information_general_pdf.html   (Thymeleaf del PDF)
└── ../frontend/                                     (HTML, CSS y JavaScript)
```

El frontend se mantiene en la carpeta hermana `frontend/`. Maven lo empaqueta
como recursos `static/` en el JAR para conservar las mismas rutas y el despliegue
único. Las entidades JPA están en `entity/`; las consultas y operaciones
de persistencia viven en `repository/`, y los servicios contienen la lógica de
negocio. Las tablas heredadas conservan sus nombres y columnas en MySQL; Hibernate
no genera ni modifica el esquema (`ddl-auto: none`).

## Configuración

La configuración privada se mantiene fuera del código fuente en
`backend-java/config/application-secrets.yml`. Para crearla, copia
`backend-java/config/application-secrets.example.yml` y reemplaza los valores
de ejemplo. El archivo privado está excluido de Git; la plantilla no debe
contener credenciales reales.

El archivo define la conexión `spring.datasource.*`, las credenciales de
TokenService y, de forma opcional, las credenciales de Gemini y ajustes de
correo y reportes. TokenService firma, valida y renueva los tokens de sesión;
ZInventory no necesita una clave JWT local.

La opción `app.demo-access.enabled` controla el botón **SOLICITAR ACCESO DEMO**.
Déjala en `false` salvo que ejecutes una instalación de demostración con una
base de datos de prueba aislada. Cuando está activa, cualquier visitante puede
crear una cuenta con permisos de administrador. Cambiar esta opción requiere
reiniciar la aplicación; desactivarla no elimina cuentas demo existentes.

En Docker Compose, el archivo de secretos se monta en solo lectura dentro del
contenedor. La configuración MySQL se lee de `spring.datasource.*` y no requiere
un archivo `.env` ni variables exportadas.

La voz en vivo usa Gemini Live por WebSocket desde el navegador y un token
efímero de un solo uso emitido por el backend; la llave permanente nunca se
envía al navegador.

El login comprueba las credenciales contra los usuarios de ZInventory y solicita
el JWT a TokenService. El frontend lo envía como
`Authorization: Bearer <token>`. ZInventory delega la validación y la renovación
a TokenService usando el `crypto.service-token` configurado como
`app.token-service.request-token`; ese secreto permanece en el backend. El JWT
dura 2 minutos y se renueva al acercarse el vencimiento. Tras 1 minuto sin
actividad aparece un aviso; al completar 2 minutos de inactividad se cierra la
sesión.

Los permisos se resuelven por `idrole` de `userbyrole` y `role`; solo se
consideran activos los usuarios, asociaciones y roles con estado `1`. El JWT
emitido por TokenService transporta los IDs de rol; el backend vuelve a consultar
los roles activos en la base de datos para autorizar cada solicitud:

| Operación | `1` ADMINISTRADOR | `5` JEFE STOCK | `3` INGRESOS | `4` VENTAS | `2` CONSULTA |
|---|:---:|:---:|:---:|:---:|:---:|
| Consultar inventario y catálogos | Sí | Sí | Sí | Sí | Sí |
| Consultar reportes (`/InformationGeneral*`) | Sí | Sí | No | No | Sí |
| Registrar productos (`POST /AddProducto`) | Sí | Sí | Sí | No | No |
| Registrar entradas (`POST /EntradaStockConPrecio`) | Sí | Sí | No | No | No |
| Registrar ventas (`POST /ActualizarStock`) | Sí | Sí | No | Sí | No |
| Administrar catálogos, actualizar o eliminar productos | Sí | No | No | No | No |
| Usar asistente de voz | Sí | Ingresos y ventas | Registro de productos | Ventas | Solo consultas |
| Confirmar cambios propuestos por voz | Sí | Sí | Registro de productos | Ventas | No |

**Alcance del asistente por rol**

- `ADMIN`: puede usar todas las herramientas disponibles y confirmar
  propuestas.
- `CONSULTA`: puede ejecutar herramientas de solo lectura. No puede proponer ni
  confirmar escrituras.
- `INGRESOS`: puede consultar inventario y proponer el registro de productos.
- `VENTAS`: puede consultar inventario y proponer ventas.
- `JEFE STOCK`: puede registrar productos, entradas y ventas; también consultar
  reportes. La administración de catálogos, cambios generales y eliminaciones
  sigue reservada a `ADMIN`.

Las rutas de salud, los recursos estáticos y los endpoints de login,
recuperación y restablecimiento de contraseña son públicos. Las rutas no
incluidas en las reglas anteriores requieren `ADMIN`.

El asistente de voz también conserva propuestas pendientes en una sesión HTTP.
Esa sesión solo guarda el estado temporal; el token validado por TokenService
sigue siendo obligatorio para autenticar y autorizar cada solicitud.

El asistente de voz usa operaciones cerradas del backend: buscar productos
(detalle máximo 20 variantes, con total de coincidencias y suma de stock calculados
sobre todos los resultados), consultar categorías/géneros/colores/tallas/estilos y
leer los 10 movimientos recientes. Puede proponer crear productos o categorías
y colores, ingresar stock, cambiar el nombre de un producto o el precio de una
variante, y ocultar productos o variantes cambiando su estado. Cada escritura
queda pendiente en la sesión autenticada y requiere confirmación explícita; no
se envía SQL ni se permite borrar movimientos, usuarios o credenciales.
También puede proponer tallas nuevas, siempre asociadas a una categoría y un
género existentes; valida la combinación antes de proponerla para evitar duplicados.
También puede proponer lotes de colores, tallas, marcas, estilos y productos con
validación conjunta y confirmación antes de guardar. Los duplicados de catálogos
se informan y omiten; para presentaciones de producto existentes, solicita
decidir si se agregan unidades al stock o se excluyen.
Al crear productos valida categoría, género, color, marca, estilo y talla contra
los catálogos activos. Si falta una característica, pregunta antes de agregarla.
Los productos de botas se guardan como “Botas de Seguridad” y usan “Negro”
cuando no se indicó otro color.
En búsquedas, solo aplica los filtros expresados en la pregunta actual, salvo
que el usuario haga una referencia explícita al contexto anterior.
Las búsquedas también aceptan precio exacto (`priceEquals`) y límites estrictos:
`priceGreaterThan` para mayor que y `priceLessThan` para menor que. Por ejemplo,
“¿cuántas botas hay con valor mayor a 50000?” filtra las presentaciones de botas
con precio superior a 50000 y devuelve tanto el total de presentaciones como las
unidades disponibles en esas presentaciones.

También puedes definir `MYSQL_URL` con los componentes URI de MySQL (usuario,
contraseña, servidor, puerto y nombre de la base). Codifica en URL los
caracteres especiales de la contraseña. Si existe, esta variable tiene
prioridad sobre `spring.datasource.*`.

Variables de entorno soportadas:

| Variable                     | Uso                                 |
|------------------------------|-------------------------------------|
| `MYSQL_URL`                  | URL MySQL con credenciales          |
| `PORT`                       | Puerto del servidor (default 8080)  |
| `REPORT_COMPANY_NAME`        | Nombre en el PDF                    |
| `REPORT_COMPANY_LOGO`        | URL del logo en el PDF              |
| `REPORT_COMPANY_ADDRESS`     | Dirección en el PDF                 |
| `REPORT_COMPANY_PHONE`       | Teléfono en el PDF                  |

## Cómo ejecutar

```bash
cd backend-java
mvn spring-boot:run
```

Por defecto arranca en `http://localhost:8080`.
Cambia el puerto definiendo la variable de entorno `PORT`.

Construir jar:

```bash
mvn -DskipTests package
java -jar target/inventorio-1.0.0.jar
```

## Docker

Desde la raíz del repositorio, crea `backend-java/config/application-secrets.yml`
a partir de la plantilla. No se requiere `.env`: Compose monta el archivo en modo
solo lectura en `/app/config/application-secrets.yml` y la aplicación lee allí la
conexión MySQL y los secretos privados. Opcionalmente se pueden ajustar
`MAIL_SERVICE_URL`, `RESET_BASE_URL` y las variables
`REPORT_COMPANY_*` en el entorno. `RESET_BASE_URL` define la URL incluida en los
correos de activación y recuperación; su valor predeterminado es
`https://zinventory-dev.dotacioneszambrano.com`.
Después ejecuta:

```bash
docker compose up --build -d
```

Docker construye el JAR con Maven en una etapa de compilación y lo ejecuta sobre
una imagen Java 17 JRE mínima con usuario sin privilegios. El archivo de secretos
no se incluye en la imagen; se monta como solo lectura al iniciar el contenedor.

ZInventory envía recuperación e invitaciones por HTTPS a `/api/send-backend`.
Antes de cada envío pide a TokenService un token B2B de corta duración y reenvía
su sobre cifrado sin descifrarlo en `Authorization: Bearer`. MailService pasa
ese mismo valor a `/tokenService/validate`. Configura
`app.token-service.request-token` con el `crypto.service-token` de TokenService:
ZInventory lo usa en el header `X-Encrypt-Token` para solicitar tokens de sesión
y tokens B2B. Esa credencial nunca se envía a MailService; MailService recibe el
sobre cifrado generado por TokenService. Las llamadas a `/tokenService/generate`
siguen el envelope cifrado de EncryptService.

Al configurar el archivo privado, copia el valor de `crypto.service-token` de los
secretos de TokenService a `app.token-service.request-token` de ZInventory. No
copies allí `crypto.web-token` ni el `token-service.api-token` interno de
MailService. El token B2B se solicita en cada envío y vence a los 120 segundos.

## Endpoints principales

**Salud**
- `GET  /health`, `GET /ping`, `GET /activador`

> La ruta `/` sirve el frontend (`index.html` como welcome page); `/health` se
> conserva para comprobar el estado de la API.

**Autenticación (JWT Bearer)**
- `POST /Login`
- `GET  /CheckSession`
- `POST /Logout`
- `POST /RecuperarPassword`
- `POST /ResetPassword`

**Acceso demo** (solo cuando `app.demo-access.enabled: true`)
- `GET  /DemoAccessStatus` indica si el botón de solicitud está activo.
- `POST /DemoAccess` crea una cuenta demo con perfil administrador; requiere body cifrado como las demás solicitudes JSON.

Las cuentas creadas desde el módulo de usuarios permanecen inactivas hasta que
su propietario abre el enlace de activación y define una contraseña. El enlace
vence en 30 minutos. Si el primer envío falla, el aviso de creación permite
reintentarlo; las cuentas pendientes no aparecen en la lista de usuarios activos.

El módulo **Gestión de usuarios** lista únicamente cuentas activas. Su acción
**Eliminar** realiza una desactivación lógica: conserva la cuenta y deshabilita
sus roles. No se puede desactivar la propia cuenta ni el último administrador.
`DELETE /Usuarios/{id}` está restringido a administradores.

`/Login` responde `accessToken`, `tokenType`, `expiresIn`, `usuario` y `roles`.
Todas las rutas de inventario requieren `Authorization: Bearer <accessToken>`,
excepto las rutas de salud y los recursos estáticos del frontend.

**Productos**
- `GET  /GetProductos`
- `POST /AddProducto`
- `POST /DeleteProductos`

**Stock**
- `POST /ActualizarStock` (SALIDA)
- `POST /EntradaStock`
- `POST /EntradaStockConPrecio`

### Política de precio mínimo de venta

La regla se evalúa completamente en Java. Se permite la venta cuando el precio
de venta es igual o mayor al precio de compra de la variante; si es menor, el
backend rechaza la operación antes de descontar el stock o registrar el
movimiento. Esta validación no requiere tabla ni función en MySQL.

**Catálogos**
- `GET  /GetCategorias`, `POST /AddCategoria`
- `GET  /GetGeneros`
- `GET  /GetColores`, `POST /AddColor`
- `GET  /GetTallas`, `GET /GetTallasPorCategoriaGenero`,
  `GET /GetTallasPorCategoria`, `GET /GetTallasValidas`
- `GET  /GetEstilosUnicos`
- `GET  /GetNombresProductos`

**Reporte**
- `GET  /InformationGeneral` (llama al SP `InformationGeneral`)
- `GET  /InformationGeneralPdf?format=pdf|html` (Thymeleaf + OpenHTMLtoPDF)

**Asistente de voz**
- `POST /api/voice-assistant/live-session`
- `POST /api/voice-assistant/tools`
- `POST /api/voice-assistant/turn`
- `POST /api/voice-assistant/confirm`
- `POST /api/voice-assistant/cancel`

**Parametrización** (solo `ADMIN` y `JEFE STOCK`)
- `GET /GetParametrizaciones` lista las tablas activas de `parametrizaciones`.
- `GET /GetOpcionesParametrizacion?tabla=colores` consulta opciones activas e inactivas.
- `GET /GetDependenciasParametrizacion?tipo=categorias` consulta datos para relaciones.
- `POST /AddOpcionParametrizacion` agrega una opción desde el body.
- `POST /UpdateEstadoParametrizacion` cambia el estado desde el body.
- `POST /DeleteOpcionParametrizacion` desactiva la opción desde el body, conservando el registro.
- `GET  /api/voice-assistant/pending`

## Decisiones de arquitectura

- **Persistencia:** entidades JPA y repositorios Spring Data JPA encapsulan el
  acceso a las tablas. El esquema existente no se crea ni modifica
  automáticamente (`ddl-auto: none`).
- **Contraseñas:** PBKDF2-HMAC-SHA-256 del JDK con salt aleatorio y 600.000
  iteraciones. El backend solo acepta este formato; las cuentas con hashes
  anteriores deben restablecer su contraseña.
  La columna `usuarios.password` debe permitir al menos 100 caracteres (se
  recomienda `VARCHAR(255)`).
- **Autenticación:** TokenService firma, valida y renueva los JWT Bearer de 2
  minutos. ZInventory conserva la autenticación de credenciales y consulta los
  roles activos localmente. La cookie de sesión guarda el estado temporal del
  asistente de voz.
- **Agrupación de validaciones:** solicitudes concurrentes con el mismo token
  comparten la consulta a TokenService durante 2 segundos, reduciendo llamadas
  repetidas durante cargas paralelas.
- **Carga del inventario:** las categorías se consultan una vez al iniciar;
  colores y géneros se cargan al abrir el formulario de producto. El navegador
  conserva el orden de SQL y agrupa la creación de opciones y tarjetas.
- **Origen web:** frontend y API se sirven desde el mismo origen; no se configura
  CORS.
- **Reportes y movimientos:** las llamadas al procedimiento `InformationGeneral`
  y las operaciones del historial de movimientos se encapsulan en repositorios.
- **Errores y logs:** `@RestControllerAdvice` da forma a los errores; SLF4J no
  registra contraseñas, tokens completos ni credenciales.

## Compilación

- `mvn clean package` compila y empaqueta el backend.
- La app y los recursos frontend se sirven desde el JAR con las mismas rutas.
- La verificación completa de consultas JPA requiere ejecutar los flujos sobre
  una base MySQL con el esquema de inventario.
- `mvn test` ejecuta pruebas del contrato de cifrado con EncryptService. No
  cubre todavía flujos funcionales contra MySQL ni un navegador real.

# Cifrado entre servicios

ZInventory usa el mismo token API global, endpoint y envelope que TokenService
y el navegador. La llave AES maestra vive en EncryptService y ZInventory nunca
la recibe. La autenticación de usuario mediante sesión sigue protegiendo las
funciones de negocio y es independiente del cifrado.
