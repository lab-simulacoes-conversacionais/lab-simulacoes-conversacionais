// Habilidades da BNCC vinculadas a partir da busca, que vem do servidor pelo HTMX: comum ao editor de cenário
// (cenario-editor.js) e ao pedido de sugestão pela IA (sugestao.js). Carregar antes desses dois scripts.
//
// listaDeHabilidades(lista, modelo, aoMudar) liga a <ul> das vinculadas ao <template> do item e devolve:
// - tratarClique(evento): trata o "Vincular" de um resultado da busca e o "Remover" de uma vinculada, e diz se o
//   clique era um desses, para quem delega os cliques parar ali;
// - buscarSemEnviar(campo): Enter no campo de busca busca, em vez de enviar o formulário.
// aoMudar é chamado depois de cada habilidade vinculada ou removida.
window.listaDeHabilidades = (lista, modelo, aoMudar) => {
  const adicionar = (codigo, descricao) => {
    if (lista.querySelector(`[data-habilidade="${CSS.escape(codigo)}"]`)) return;
    const item = modelo.content.firstElementChild.cloneNode(true);
    item.dataset.habilidade = codigo;
    item.querySelector("input").value = codigo;
    item.querySelector("strong").textContent = codigo;
    item.querySelector("span").textContent = descricao;
    item.querySelector("[data-remover]").setAttribute("aria-label", `Remover ${codigo}`);
    lista.append(item);
    aoMudar();
  };

  const tratarClique = (evento) => {
    const vincular = evento.target.closest("[data-vincular]");
    if (vincular) {
      adicionar(vincular.dataset.vincular, vincular.dataset.descricao);
      vincular.textContent = "Vinculada";
      vincular.disabled = true;
      return true;
    }
    const remover = evento.target.closest("[data-remover]");
    if (remover) {
      remover.closest("li").remove();
      aoMudar();
      return true;
    }
    return false;
  };

  const buscarSemEnviar = (campo) => {
    campo.addEventListener("keydown", (evento) => {
      if (evento.key === "Enter") evento.preventDefault();
    });
  };

  return { tratarClique, buscarSemEnviar };
};
