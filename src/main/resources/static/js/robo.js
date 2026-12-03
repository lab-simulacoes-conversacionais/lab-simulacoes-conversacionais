// Robô guardado para outro uso (fora da tela de login por enquanto): fica parado e só os olhos dele
// acompanham o mouse pela tela; quando o cursor sai da janela ou encosta nele, fecha os olhinhos de alegria.
// O markup dele está comentado em login.html. Só com mouse e sem o pedido de movimento reduzido do sistema
// (cursor.js, que precisa vir antes deste script).
(() => {
  const robo = document.querySelector("[data-robo]");
  if (!robo) return;
  const olhar = robo.querySelector("[data-robo-olhar]");
  robo.classList.add("feliz");

  // Centro do visor, em fração do tamanho do robô (ver o viewBox do rosto em login.html).
  const VISOR_X = 0.619;
  const VISOR_Y = 0.274;

  seguirOCursor((cursor) => {
    if (!cursor) {
      olhar.setAttribute("transform", "translate(0 0)");
      robo.classList.add("feliz");
      return;
    }
    const area = robo.getBoundingClientRect();
    const direcao = direcaoDoOlhar(
      cursor, area.left + area.width * VISOR_X, area.top + area.height * VISOR_Y, 220);
    olhar.setAttribute("transform", `translate(${(direcao.x * 26).toFixed(1)} ${(direcao.y * 18).toFixed(1)})`);
    const tocando = cursor.x >= area.left && cursor.x <= area.right && cursor.y >= area.top && cursor.y <= area.bottom;
    robo.classList.toggle("feliz", tocando);
  });
})();
