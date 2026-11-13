/*
 * Picker de sede del formulario de entidad (D-042). Un clic en el mapa escribe
 * latitud/longitud en los inputs numéricos; esos inputs también se pueden
 * editar a mano, con o sin el mapa.
 */
(function () {
  "use strict";

  function iniciar(el) {
    if (typeof L === "undefined") return;
    var form = el.closest("form");
    var inputLat = form.querySelector("[data-mapa-sede-lat]");
    var inputLng = form.querySelector("[data-mapa-sede-lng]");
    var latInicial = parseFloat(inputLat.value);
    var lngInicial = parseFloat(inputLng.value);
    var tieneCoordenadas = !isNaN(latInicial) && !isNaN(lngInicial);
    var centro = tieneCoordenadas
        ? [latInicial, lngInicial]
        : [parseFloat(el.dataset.centroLat), parseFloat(el.dataset.centroLng)];
    var zoom = tieneCoordenadas ? 15 : (parseInt(el.dataset.zoom, 10) || 11);

    var mapa = L.map(el, { scrollWheelZoom: false }).setView(centro, zoom);
    L.tileLayer(el.dataset.tiles, { maxZoom: 19, attribution: el.dataset.atribucion }).addTo(mapa);

    var marcador = tieneCoordenadas ? L.marker(centro).addTo(mapa) : null;

    function marcar(lat, lng) {
      if (marcador) {
        marcador.setLatLng([lat, lng]);
      } else {
        marcador = L.marker([lat, lng]).addTo(mapa);
      }
      inputLat.value = lat.toFixed(6);
      inputLng.value = lng.toFixed(6);
    }

    mapa.on("click", function (evento) {
      marcar(evento.latlng.lat, evento.latlng.lng);
    });

    // Si se edita a mano, el marcador acompaña (sin volver a centrar el mapa).
    function sincronizarDesdeInputs() {
      var lat = parseFloat(inputLat.value);
      var lng = parseFloat(inputLng.value);
      if (isNaN(lat) || isNaN(lng)) {
        return;
      }
      if (marcador) {
        marcador.setLatLng([lat, lng]);
      } else {
        marcador = L.marker([lat, lng]).addTo(mapa);
      }
    }
    inputLat.addEventListener("change", sincronizarDesdeInputs);
    inputLng.addEventListener("change", sincronizarDesdeInputs);
  }

  document.querySelectorAll("[data-mapa-sede]").forEach(iniciar);
})();
