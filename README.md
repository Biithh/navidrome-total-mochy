# Navidrome Total para Mochy Music

Un módulo (`.mochypck`) que convierte tu servidor **Navidrome** en el **catálogo** de
[Mochy Music](https://github.com/realidkroo/Mochy-Music). Mochy usa entonces sus propias pantallas
con los datos de tu servidor:

- **Álbumes**: entras y ves todas las canciones para elegir la que quieras, con la descripción del álbum.
- **Artistas**: canciones populares, álbumes, sencillos y EP, recopilatorios, artistas similares,
  biografía y botón de seguir (marca al artista con estrella en Navidrome).
- **Búsqueda**: canciones, artistas, álbumes y playlists; cada resultado abre su página.
- **Inicio**: escuchado recientemente, añadido recientemente, lo que más escuchas, mezcla aleatoria,
  tus playlists, favoritos, descubre y mejor valorados, más chips de géneros.
- **Géneros**, **playlists** (incluida una de «Canciones favoritas»), **radio** basada en canciones
  similares que no se acaba, **letras sincronizadas** del servidor.
- **Reproducción directa** desde tu servidor en calidad original/lossless o transcodificada
  (FLAC, Opus 192, MP3 320/128), con una calidad distinta para datos móviles si quieres.
- **Escritura en el servidor**: me gusta, seguir artistas, crear, renombrar o borrar playlists, y
  añadir o quitar canciones.
- **Reproduciendo ahora y escuchas** en Navidrome (y en Last.fm/ListenBrainz si los tienes conectados
  allí). Las descargas no cuentan como escuchas.
- **Seguir escuchando**: el módulo guarda en Navidrome la cola de lo que suena. Al abrir Mochy en otro
  móvil (o en otro reproductor compatible, como Feishin) sale la fila «Seguir escuchando» en Inicio y
  puedes continuar desde la canción en la que ibas. Empieza la canción desde el principio: Mochy no le
  dice al módulo en qué segundo vas.

> La integración de Navidrome que trae Mochy es de tipo «integración de servicio». En su búsqueda,
> tocar un artista o un álbum solo vuelve a buscar su nombre. Este módulo es un **catálogo**, así que
> Mochy abre sus páginas reales de álbum y artista.

## Descargar

El código y las versiones están en [github.com/Biithh/navidrome-total-mochy](https://github.com/Biithh/navidrome-total-mochy).
En las [releases](https://github.com/Biithh/navidrome-total-mochy/releases) está `navidrome-total.mochypck`, la
versión sin servidor dentro. Lee antes «Qué versión usar»: con Mochy 10.3.2 tienes que compilar la tuya.

## Instalar en el móvil

1. Pasa el `.mochypck` al móvil (ver «Qué versión usar» más abajo).
2. En Mochy: **Settings → Modules → Module packs (.mochypck)** y añade el archivo. Como es un pack de
   la comunidad, Mochy enseña un aviso con lo que hace: acéptalo.
3. Abre **Navidrome Total** y rellena **Server URL**, **Username** y **Password**. Si tu servidor está
   en tu red local o en Tailscale (`http://192.168.x.x:4533`, `100.x.x.x`), activa
   **Local network & Tailscale** y **Allow HTTP** en **Settings → Security & privacy**.
4. Mochy solo usa **un catálogo a la vez**: el primero que esté activo en tu lista de módulos. Si
   también tienes el pack de YouTube Music (mochy-essentials), pon Navidrome Total por encima en la
   lista o desactiva el de YouTube. Si no, Inicio y Búsqueda seguirán saliendo de YouTube.
5. Con el botón de prueba del módulo puedes comprobar la conexión: dice si la URL, el usuario o la
   contraseña fallan.

## Qué versión usar

Mochy solo deja que un pack de la comunidad se conecte a los servidores que el pack lleva escritos
dentro (`assets/mochy-domains.txt` en su APK). **En Mochy 10.3.2 no hay forma de aprobar otro
servidor**, así que hace falta una versión hecha para tu servidor. Se compila así:

```powershell
.\build.ps1 -Dominio navidrome.tudominio.com
```

y sale `dist\navidrome-total-navidrome.tudominio.com.mochypck`. Sirve para cualquier servidor: público,
de casa o por Tailscale. Puedes poner varios separados por comas (hasta 64), o usar
`.\build.ps1 -Preguntar` para que te lo pregunte. Compilar necesita el JDK 21 y el Android SDK (ver
«Compilar»).

El código de Mochy que todavía no ha salido en una versión añade una opción para aprobar a mano un
servidor **público con HTTPS** desde la página del módulo (**Recent network activity → + → Allowed
websites → Allow this website**). Para eso sirve `navidrome-total.mochypck`, la versión que no lleva
ningún servidor dentro: con Mochy 10.3.2 todavía no puede conectarse a nada.

> **Favoritos como «Me gusta» de Mochy.** Mochy solo pasa a su lista «Me gusta» los favoritos de un
> servicio desde su integración de Navidrome normal (es la única que su sincronización conoce). Si la
> dejas con sesión iniciada y con la sincronización de favoritos activada, tus canciones con estrella
> pasan a «Me gusta», con su portada de corazón y su descarga automática, y se reproducen con este
> módulo. La lista «Canciones favoritas» del propio módulo lleva una portada fija de corazón.

## Opciones del módulo

| Opción | Qué hace |
|---|---|
| Stream quality (Wi-Fi) | Original/Lossless (por defecto), FLAC, Opus 192, MP3 320, MP3 128 |
| Stream quality (mobile data) | La misma que en Wi-Fi, o una más ligera para datos |
| Auth mode | Token (recomendado) o Legacy para servidores Subsonic antiguos/LDAP |
| Share what you play with Navidrome | «Reproduciendo ahora», escuchas y la cola para «Seguir escuchando». Mochy no avisa a los módulos de cuándo empieza o acaba una canción, solo de cuándo pide su audio, así que el módulo lo deduce: cuenta la escucha cuando pasa la mitad de la canción (o 4 minutos) sin que se pida otra, e ignora las peticiones que llegan en ráfaga (descargas, saltar rápido). Si saltas muy rápido entre canciones, o descargas una sola canción mientras no suena nada, alguna escucha puede contarse mal. |

Si pones la calidad de Mochy en «Low» o activas el ahorro de datos, el módulo baja a MP3 128 en vez
de mandar lossless.

## Compilar

Hace falta el JDK 21 (ya instalado en `C:\Program Files\Microsoft\jdk-21.0.13.103-hotspot`) y el
Android SDK (`%LOCALAPPDATA%\Android\Sdk`, puesto en `local.properties`). No hace falta Android Studio.

```powershell
.\build.ps1
```

Pasa las pruebas y deja el pack en `dist\`. Con `-Dominio` lo hace para un servidor concreto (ver
«Qué versión usar»).

## Estructura

- `module/`: el módulo en Kotlin (`NavidromeTotalModule.kt`) y sus pruebas contra un Navidrome falso,
  incluida una que pasa todo por el puente JSON real de Mochy.
- `app/`: el envoltorio de Android que lo convierte en el APK que lleva el pack.
- `pack.json`: los datos del pack (id `navidrometotal`, para no chocar con el módulo `navidrome` de Mochy).
- `sdk/`: copia del SDK de módulos de Mochy (`modules/api`, `modules/bridge`, `modules/pack`) del commit
  de `sdk/UPSTREAM_COMMIT.txt`. Si Mochy cambia su API, vuelve a copiar esas carpetas.

## Créditos y licencia

Basado en la API de módulos de **Mochy Music** de realidkroo
([github.com/realidkroo/Mochy-Music](https://github.com/realidkroo/Mochy-Music)), GPL-3.0. Este
módulo también es GPL-3.0 (ver `LICENSE`).
