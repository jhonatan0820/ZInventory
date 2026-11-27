# ZInventory — Dotaciones Zambrano

Aplicación web de inventario. Spring Boot sirve la API y el frontend desde un
mismo origen, con persistencia en MySQL.

## Problema

El inventario requiere registrar productos y sus presentaciones —por ejemplo,
color, talla y precio— además de controlar entradas, ventas y existencias.
Registrar estos datos en flujos separados puede causar variantes duplicadas,
descuadres de stock y movimientos difíciles de verificar. También se necesita
consultar el inventario sin depender de navegar manualmente todos los catálogos.

## Solución

ZInventory reúne la gestión de productos, catálogos, inventario, ventas y
reportes en una aplicación web. Incluye un asistente de voz para consultar datos
y proponer cambios con confirmación explícita antes de escribir en la base.

Las altas masivas reúnen colores, tallas, marcas, estilos y productos; validan el
lote completo antes de proponerlo, omiten duplicados de catálogo y preguntan qué
hacer con presentaciones ya existentes. Las ventas requieren identificar la
presentación, cantidad y precio, y registran el movimiento de salida asociado.

## Desarrollo y herramientas

- **Backend:** Java 17, Spring Boot 3, Spring MVC, Spring Data JPA y JDBC.
- **Base de datos:** MySQL con el esquema existente; Hibernate no crea ni altera
  tablas automáticamente.
- **Frontend:** HTML, CSS y JavaScript sin framework. Maven lo incluye en el JAR
  como contenido estático.
- **Asistente de voz:** Gemini Live y herramientas de backend con operaciones
  permitidas y confirmación de escrituras.
- **Reportes:** Thymeleaf, Jsoup y OpenHTMLtoPDF.
- **Build y despliegue:** Maven y Docker Compose; contenedor Java 17 con usuario
  sin privilegios.

La aplicación se organiza por capas: controladores HTTP, servicios de negocio,
repositorios y entidades de persistencia. El frontend y la API se sirven en el
mismo origen para compartir la sesión autenticada. Las credenciales y llaves se
mantienen en un archivo externo ignorado por Git, nunca en el código o la imagen.

## Especificaciones importantes

- Java 17 y Maven 3.9 o superior.
- MySQL debe tener el esquema de inventario y el procedimiento
  `InformationGeneral` requeridos por los reportes.
- `ddl-auto: none`: el backend no modifica automáticamente el esquema.
- Cada operación de escritura del asistente queda pendiente y requiere
  confirmación explícita.
- La API requiere JWT Bearer emitido por TokenService para inventario y aplica
  permisos según los roles activos asociados a cada usuario.
- Los movimientos de inventario preservan el historial; ventas generan una
  salida vinculada a la presentación.
- Las contraseñas se almacenan con PBKDF2-HMAC-SHA-256.
- El asistente usa un token efímero para conectar Gemini Live; la llave
  permanente permanece en el backend.
- El backend centraliza la firma, validación y renovación de sesiones en
  TokenService. La credencial de integración permanece en los secretos del
  servidor y no llega al navegador.
- La imagen Docker compila y empaqueta el backend con `-DskipTests`; la
  verificación de los flujos funcionales requiere una base de datos MySQL con
  el esquema de inventario.

## TokenService, correo y sesiones

ZInventory comprueba las credenciales en su base de datos y solicita a
TokenService el token de sesión. Las solicitudes autenticadas se validan y
renuevan mediante TokenService; los roles vigentes se consultan en MySQL. El
backend obtiene la credencial de TokenService de
`app.token-service.request-token` en `backend-java/config/application-secrets.yml`.
Ese valor corresponde a `crypto.service-token` de TokenService y solo se envía
al servicio en `X-Encrypt-Token`.

Para recuperación de contraseña e invitaciones, ZInventory obtiene un token
B2B de corta duración y lo reenvía a
`POST https://mailservice.dotacioneszambrano.com/api/send-backend` como
`Authorization: Bearer`. Se conserva el sobre cifrado devuelto por TokenService
para que MailService pueda validar ese mismo valor. La credencial interna no se
envía a MailService. Los cuerpos de correo viajan como JSON por HTTPS; las
llamadas internas a TokenService usan el envelope de EncryptService.

Los enlaces de activación y recuperación usan
`https://zinventory-dev.dotacioneszambrano.com` como base predeterminada y
terminan en `/reset.html#token=...`. Se puede cambiar con `RESET_BASE_URL`.

## Carga de datos

La pantalla de inventario evita repetir la consulta de categorías, carga colores
y géneros al abrir el formulario de producto, y usa el orden devuelto por SQL al
pintar la lista. Las opciones y tarjetas se construyen por lotes para reducir
trabajo del navegador. Las validaciones simultáneas del mismo token se agrupan
durante una ventana de 2 segundos para evitar llamadas duplicadas a TokenService.

## Requisitos

- JDK 17 o superior
- Maven 3.9 o superior
- MySQL con el esquema de inventario existente

## Configuración y ejecución local

1. Copia `backend-java/config/application-secrets.example.yml` como
   `backend-java/config/application-secrets.yml`.
2. Reemplaza los valores de MySQL y los marcadores `REPLACE_*`. Configura el
   token API de TokenService. Completa la llave de Gemini solo si usarás las
   funciones de voz.
3. Conserva `app.demo-access.enabled: false` salvo que esta instalación sea un
   demo con una base de datos aislada. Consulta la sección **Acceso al ambiente
   demo** antes de activarlo.
4. Desde `backend-java`, ejecuta:

   ```powershell
   mvn spring-boot:run
   ```

5. Abre <http://localhost:8080>.

`backend-java/config/application-secrets.yml` y los archivos `.env` locales están
excluidos de Git. La plantilla `application-secrets.example.yml` no contiene
credenciales y sí se versiona. Nunca copies credenciales reales a ella.

## Docker Compose

Prepara `backend-java/config/application-secrets.yml` como se indicó arriba. La
conexión MySQL se toma de `spring.datasource.*` en ese archivo; no necesitas un
`.env` ni exportar `MYSQL_URL` para iniciar Compose.

```powershell
docker compose up --build -d
```

Opcionalmente define `MAIL_SERVICE_URL` (por defecto `https://mailservice.dotacioneszambrano.com`),
`RESET_BASE_URL` (por defecto `https://zinventory-dev.dotacioneszambrano.com`)
y las variables `REPORT_COMPANY_*`. Los enlaces de activación y recuperación
usan esa URL. La credencial API de
TokenService, usada por el backend para emitir, validar y renovar los tokens de
sesión y solicitar tokens B2B, se configura en `app.token-service.request-token`
dentro de `backend-java/config/application-secrets.yml`.

TokenService firma, valida y renueva los JWT de acceso (vigencia de 2 minutos).
ZInventory solicita la renovación al acercarse el vencimiento y actualiza el
token del navegador. Tras 1 minuto sin actividad aparece un aviso; al completar
2 minutos de inactividad, la sesión se cierra.

## Compilación

Desde `backend-java`:

```powershell
mvn clean package
```

Este comando compila el backend y empaqueta la aplicación y el frontend en
`backend-java/target/inventorio-1.0.0.jar`.

## Documentación técnica

Consulta [backend-java/README.md](backend-java/README.md) para los endpoints,
configuración de base de datos y detalles de persistencia.

Consulta [SECURITY_REVIEW.md](SECURITY_REVIEW.md) para el protocolo cifrado,
las verificaciones realizadas y los riesgos pendientes.

## Transporte cifrado

ZInventory, TokenService y el navegador usan el envelope global v4 de EncryptService. Sus endpoints globales de cifrado y descifrado no requieren tokens; cada operación lleva su entrada dentro de `data`. Todo ciphertext va dentro de `{ "data": "..." }` como una cadena Base64 compacta con IV y tag incluidos.

## Acceso al ambiente demo

El botón **SOLICITAR ACCESO DEMO** aparece cuando `app.demo-access.enabled` está
en `true` dentro de `backend-java/config/application-secrets.yml`. Por defecto
permanece desactivado en `application.yml`. Al solicitar acceso se crea una cuenta
activa con perfil administrador, por lo que habilítalo únicamente en una instancia
demo conectada a una base de datos aislada de pruebas. No uses datos personales ni
información real.

1. En el archivo privado, cambia la opción:

   ```yaml
   app:
     demo-access:
       enabled: true
   ```

2. Reinicia ZInventory para que Spring Boot vuelva a cargar la configuración:

   ```powershell
   docker compose up -d --force-recreate zinventory
   ```

3. Para desactivar el acceso, cambia `true` por `false` y vuelve a ejecutar el
   comando de reinicio. Las cuentas demo que ya se hayan creado no se eliminan
   automáticamente; elimina esas cuentas desde la administración o restablece
   la base demo según el procedimiento del entorno.
