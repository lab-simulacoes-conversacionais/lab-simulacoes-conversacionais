// Zoom para menos (Ctrl -): as telas continuam ocupando a janela, do mesmo tamanho, como a de login, em vez de
// encolher no centro. O zoom do navegador é a razão entre a largura da janela (outerWidth, que não muda com o
// zoom) e a da página em px CSS (innerWidth, que cresce quando o zoom diminui). Abaixo de 100%, a raiz ganha o
// zoom inverso, e --zoom deixa as alturas em vh do CSS corretas. O zoom para mais (Ctrl +) fica como está, para
// quem precisa ampliar (WCAG 1.4.4).
//
// A tela de login fica de fora: ela já se mede pela largura da janela. Num navegador em que outerWidth acompanha
// o zoom, a razão dá 1 e nada muda.
(() => {
  if (window.location.pathname.endsWith("/login")) return;
  const raiz = document.documentElement;
  const aplicar = () => {
    if (!window.outerWidth || !window.innerWidth) return;
    const zoomDoNavegador = window.outerWidth / window.innerWidth;
    const compensacao = zoomDoNavegador < 0.95 ? Math.round(100 / zoomDoNavegador) / 100 : 1;
    raiz.style.zoom = compensacao === 1 ? "" : String(compensacao);
    raiz.style.setProperty("--zoom", String(compensacao));
  };
  aplicar();
  window.addEventListener("resize", aplicar);
})();
