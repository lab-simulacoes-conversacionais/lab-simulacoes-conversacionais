// Os olhinhos do robozinho da logo (o "ó" de LABORATÓRIO) acompanham o mouse pela tela; quando o cursor sai
// da janela, voltam para o centro. Só com mouse e sem o pedido de movimento reduzido do sistema (cursor.js).
(() => {
  const robos = [...document.querySelectorAll(".marca-ia")];
  if (!robos.length) return;

  // Centro dos olhos e quanto eles podem andar sem sair do visor, nas unidades do viewBox (0 0 16 18).
  const OLHOS_X = 8 / 16;
  const OLHOS_Y = 11.35 / 18;
  const ALCANCE_X = 1.5;
  const ALCANCE_Y = 0.75;

  seguirOCursor((cursor) => {
    for (const robo of robos) {
      const olhar = robo.querySelector(".marca-ia-olhar");
      const area = robo.getBoundingClientRect();
      if (!cursor || !area.width) {
        olhar.style.translate = "";
        continue;
      }
      const direcao = direcaoDoOlhar(
        cursor, area.left + area.width * OLHOS_X, area.top + area.height * OLHOS_Y, 70);
      olhar.style.translate = `${(direcao.x * ALCANCE_X).toFixed(2)}px ${(direcao.y * ALCANCE_Y).toFixed(2)}px`;
    }
  });
})();
