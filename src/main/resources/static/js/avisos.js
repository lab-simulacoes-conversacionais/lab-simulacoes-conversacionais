// Cards de aviso no canto inferior direito da tela, para os erros de uma ação (fragmentos/mensagens :: erro)
// e os avisos ao professor na projeção (#43). Cada card fica até a pessoa fechá-lo no botão ×: nenhum some
// sozinho, para ninguém perder o que deu errado. O leitor de tela o anuncia pelo role="alert".
//
// O servidor põe o erro no lugar de sempre, marcado com data-aviso-flutuante; daqui ele vai para a área dos
// cards. Sem JavaScript, continua no lugar. Também vale para o que chega depois, pelo HTMX. O erro que já vem
// com a página (a validação de um formulário) recebe o foco, como o autofocus de antes (RNF-08, 3.3.1): um nó
// movido para o card nem sempre é anunciado de novo.
(() => {
  /** @param fixo o card não tem o botão de fechar (o da falha da resposta, que leva o "Tentar de novo") */
  const prepararCardDeAviso = (aviso, { fixo = false } = {}) => {
    if (fixo || aviso.querySelector(":scope > .aviso-fechar")) return;
    const fechar = document.createElement("button");
    fechar.type = "button";
    fechar.className = "aviso-fechar";
    fechar.setAttribute("aria-label", "Fechar aviso");
    fechar.textContent = "×";
    fechar.addEventListener("click", () => aviso.remove());
    aviso.append(fechar);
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
    return marcados;
  };

  const daPagina = levarParaOsCards(document.body);
  if (daPagina.length) {
    daPagina[0].tabIndex = -1;
    daPagina[0].focus();
  }
  new MutationObserver((mudancas) => {
    for (const mudanca of mudancas) {
      mudanca.addedNodes.forEach((no) => { if (no.nodeType === Node.ELEMENT_NODE) levarParaOsCards(no); });
    }
  }).observe(document.body, { childList: true, subtree: true });
})();
