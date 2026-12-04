// Cards de aviso no canto inferior direito da tela, para os erros de uma ação (fragmentos/mensagens :: erro)
// e os avisos ao professor na projeção (#43). Cada card ganha o botão de fechar e some sozinho depois de um
// tempo; com o mouse ou o foco sobre ele, espera mais. O leitor de tela o anuncia pelo role="alert".
//
// O servidor põe o erro no lugar de sempre, marcado com data-aviso-flutuante; daqui ele vai para a área dos
// cards. Sem JavaScript, continua no lugar. Também vale para o que chega depois, pelo HTMX.
(() => {
  const DURACAO = 8000;

  const sumirDepois = (aviso, espera) => setTimeout(() => {
    if (!aviso.isConnected) return;
    if (aviso.matches(":hover, :focus-within")) {
      sumirDepois(aviso, 2000);
      return;
    }
    aviso.classList.add("saindo");
    setTimeout(() => aviso.remove(), 250);
  }, espera);

  /** @param fixo o card fica até ser fechado (o da falha da resposta, que leva o "Tentar de novo") */
  const prepararCardDeAviso = (aviso, { fixo = false } = {}) => {
    if (aviso.querySelector(":scope > .aviso-fechar")) return;
    const fechar = document.createElement("button");
    fechar.type = "button";
    fechar.className = "aviso-fechar";
    fechar.setAttribute("aria-label", "Fechar aviso");
    fechar.textContent = "×";
    fechar.addEventListener("click", () => aviso.remove());
    aviso.append(fechar);
    if (!fixo) sumirDepois(aviso, DURACAO);
  };
  window.prepararCardDeAviso = prepararCardDeAviso;

  const areaDosCards = () => {
    let area = document.querySelector(".cards-de-aviso");
    if (!area) {
      area = document.createElement("div");
      area.className = "cards-de-aviso";
      document.body.append(area);
    }
    return area;
  };

  const levarParaOsCards = (raiz) => {
    const marcados = raiz.matches?.("[data-aviso-flutuante]") ? [raiz] : [...(raiz.querySelectorAll?.("[data-aviso-flutuante]") ?? [])];
    for (const aviso of marcados) {
      aviso.removeAttribute("data-aviso-flutuante");
      areaDosCards().prepend(aviso);
      prepararCardDeAviso(aviso);
    }
  };

  levarParaOsCards(document.body);
  new MutationObserver((mudancas) => {
    for (const mudanca of mudancas) {
      mudanca.addedNodes.forEach((no) => { if (no.nodeType === Node.ELEMENT_NODE) levarParaOsCards(no); });
    }
  }).observe(document.body, { childList: true, subtree: true });
})();
