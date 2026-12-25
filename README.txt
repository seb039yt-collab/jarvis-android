JARVIS - FASE 1 (PWA)

CONTENIDO
- index.html: estructura de la aplicación.
- styles.css: interfaz futurista adaptable a móvil.
- app.js: consola de demostración.
- manifest.webmanifest: configuración instalable.
- sw.js: caché básica para uso offline.
- icons/jarvis.svg: icono.

IMPORTANTE
Esta versión es un prototipo local. No tiene IA conectada, no escucha en segundo plano y no controla el teléfono. No introduzcas claves privadas en estos archivos.

CÓMO PUBLICAR DESDE TU ANDROID CON GITHUB PAGES
1. Descarga y descomprime este ZIP en tu teléfono (por ejemplo, con Files de Google).
2. Abre https://github.com e inicia sesión.
3. Crea un repositorio nuevo llamado jarvis-android. Puedes dejarlo público para usar GitHub Pages.
4. En el repositorio, pulsa Add file > Upload files.
5. Sube el CONTENIDO de esta carpeta (index.html, styles.css, app.js, manifest.webmanifest, sw.js y la carpeta icons). index.html debe quedar en la raíz del repositorio.
6. Pulsa Commit changes.
7. En Settings > Pages, en Build and deployment, selecciona Deploy from a branch.
8. Selecciona la rama main y la carpeta /(root), y guarda.
9. Espera a que GitHub Pages publique el sitio. La dirección tendrá el formato https://TU-USUARIO.github.io/jarvis-android/
10. Abre esa dirección en Chrome Android. Menú ⋮ > Instalar aplicación o Añadir a pantalla principal (el texto puede variar).

SI GITHUB NO PERMITE SUBIR LA CARPETA
Abre la carpeta icons y sube jarvis.svg creando la ruta icons/jarvis.svg en GitHub. Sube los demás archivos a la raíz.

SIGUIENTE FASE
Conectar un backend seguro y un proveedor de IA. Después añadiremos voz, memoria y acciones Android mediante permisos explícitos.
