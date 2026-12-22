/* Configuración de la página de prueba de temas (2.51).
   api: el servicio de códigos (worker/, lo instala worker.yml).
   client/slot: AdSense (ID de editor ca-pub-… y bloque «con premio»). Mientras estén vacíos, la página muestra un
   «anuncio de prueba» de unos segundos. La app solo ofrece la prueba cuando update.json lo enciende (try_on). */
window.PROBAR = {
  api: 'https://stradaos-pruebas.stradaoslauncher.workers.dev',
  client: 'ca-pub-6147538339346917',
  slot: ''
};
