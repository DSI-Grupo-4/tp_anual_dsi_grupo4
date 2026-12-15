# Proxy inverso: el sistema publicado en un dominio con TLS

Un único [Caddy](https://caddyserver.com) que escucha en los puertos 80 y 443
de la VM, termina TLS y reparte cada pedido según el subdominio por el que
entró. Es la puerta de entrada al despliegue: nada más necesita estar abierto
al público.

Caddy, y no nginx, por una sola razón: **pide y renueva los certificados de
Let's Encrypt solo**. Con nginx haría falta sumarle certbot, un cron de
renovación y recargar la configuración en cada emisión.

## Cómo llega un pedido

Con `https://grafana.<dominio>`:

1. El DNS resuelve ese nombre a la IP de la VM.
2. El navegador abre el 443. Ahí escucha Caddy.
3. Caddy presenta el certificado de ese subdominio y descifra.
4. Lee la cabecera `Host:`, ve `grafana.` y reenvía a `127.0.0.1:3000`,
   agregando `X-Forwarded-Proto: https` para que la aplicación de atrás sepa
   que el usuario llegó por HTTPS aunque el tramo interno sea texto plano.
5. En los paneles sin login propio, antes pide usuario y contraseña.

Corre **en la red del anfitrión**, no aislado en una red de Docker. Por eso
alcanza lo que escucha en `127.0.0.1` sin que Grafana, Prometheus, Adminer,
Mailpit, RabbitMQ ni n8n tengan que publicarse al exterior: siguen siendo
inalcanzables salvo a través de esta puerta.

No reemplaza a nadie. Los servicios siguen escuchando en sus puertos de
siempre y no se enteran de que hay un proxy, salvo `servicio-web`, al que hay
que avisarle que lea las cabeceras `X-Forwarded-*`.

## Archivos

| | |
| --- | --- |
| `Caddyfile` | Un bloque por subdominio. Agregar uno son cuatro líneas. |
| `docker-compose.yml` | El contenedor, en la red del anfitrión. |
| `.env.example` | Plantilla de `proxy/.env`, que no se versiona. |

## Puesta en marcha

1. **Un dominio apuntando a la IP de la VM.** Si la IP es dinámica, ojo: hay
   que actualizar el registro cada vez que cambie. En un proveedor de nube,
   adjuntarle una IP estática a la instancia.
2. **Abrir los puertos 80 y 443** en el firewall. El 80 no es opcional: por
   ahí valida Let's Encrypt antes de emitir cada certificado.
3. **Copiar `.env.example` a `.env`** y completarlo. El hash de la clave sale de:

   ```bash
   docker run --rm caddy:2-alpine caddy hash-password --plaintext 'la-clave'
   ```

   **Cada `$` del hash va duplicado en el `.env`.** Compose trata ese archivo
   como plantilla y se come lo que parezca una variable: de `$2a$14$zLyNs...`
   deja `$2a$14` y descarta el resto. La clave entonces no valida nunca y no
   hay ningún mensaje que lo explique.

4. `docker compose up -d`, o `./donatrack.sh up proxy`.

Los certificados quedan en el volumen `proxy_caddy-data`. Sobreviven a un
`down`, que no borra volúmenes; si se borra el volumen, se vuelven a pedir.

## Las variables que lo acompañan

Publicar en un dominio no se resuelve solo con el proxy: hay cuatro valores
que, apuntados a `localhost`, mandan a los visitantes a su propia máquina.

| Variable | Dónde | Qué gobierna |
| --- | --- | --- |
| `KEYCLOAK_PUBLIC_URL` | `keycloak/.env` | Los enlaces que ve el navegador y el `iss` de los tokens |
| `DONATRACK_WEB_URL` | `keycloak/.env` | Los redirect del cliente web en el realm |
| `DONATRACK_SWAGGER_BASES` | `keycloak/.env` | Los redirect de Swagger, sumados a los de `localhost` |
| `KEYCLOAK_URL` y `SERVER_FORWARD_HEADERS_STRATEGY` | `servicio-web/.env` | A dónde manda el navegador y con qué esquema arma el retorno |
| `KEYCLOAK_ISSUER` | `.env` de cada API | Contra qué emisor validan los tokens |

**Estos valores son del despliegue, no del proyecto: no se copian al `.env` de
una máquina de desarrollo.** Si alguien pone en la suya el
`KEYCLOAK_ISSUER` del dominio, su Keycloak local va a seguir emitiendo tokens
con `iss: http://localhost:8180` y todas las APIs se los van a rechazar. Sin
esas variables, cada quien sigue trabajando en `localhost` como siempre.

Las APIs no necesitan el dominio para hablar con Keycloak: siguen pidiéndole
las claves por `localhost`. Lo único que cambian es el emisor que esperan.

## Acceso a RabbitMQ

`https://rabbit.<dominio>` usa el login propio de RabbitMQ. Caddy no pide la
clave del panel ni reemplaza la cabecera `Authorization`: hacerlo interfiere
con las llamadas de la consola a `/api/*` y puede dejar la pantalla en blanco.
La cuenta debe existir en RabbitMQ de la VM; una cuenta creada solo en el
RabbitMQ local no se copia al servidor. `RABBIT_BASIC` ya no se utiliza.

Después de actualizar el repo en la VM, recrear únicamente el proxy:

```bash
docker compose -f proxy/docker-compose.yml up -d --force-recreate proxy
```

Si el navegador conserva credenciales del proxy, probar en una ventana privada.
