// Olhos que acompanham o mouse, comuns aos robozinhos da marca (marca.js) e do login (robo.js). Carregar antes
// desses scripts.
//
// seguirOCursor(desenhar) chama desenhar(cursor) a cada movimento do mouse, no máximo uma vez por quadro, com
// cursor = { x, y } na janela, ou null quando ele sai da janela. Devolve false, sem ligar nada, sem mouse ou com o
// pedido de movimento reduzido do sistema.
window.seguirOCursor = (desenhar) => {
  if (!window.matchMedia("(pointer: fine) and (prefers-reduced-motion: no-preference)").matches) return false;
  let cursor = null;
  let quadro = 0;
  const agendar = () => {
    if (!quadro) {
      quadro = requestAnimationFrame(() => {
        quadro = 0;
        desenhar(cursor);
      });
    }
  };
  document.addEventListener("pointermove", (evento) => {
    cursor = { x: evento.clientX, y: evento.clientY };
    agendar();
  });
  document.documentElement.addEventListener("pointerleave", () => {
    cursor = null;
    agendar();
  });
  return true;
};

// Para onde o olhar vai: na direção do cursor a partir do centro (cx, cy), com força de 0 a 1 que chega ao máximo
// a `raio` pixels de distância.
window.direcaoDoOlhar = (cursor, cx, cy, raio) => {
  const dx = cursor.x - cx;
  const dy = cursor.y - cy;
  const distancia = Math.hypot(dx, dy) || 1;
  const forca = Math.min(1, distancia / raio);
  return { x: dx / distancia * forca, y: dy / distancia * forca };
};
