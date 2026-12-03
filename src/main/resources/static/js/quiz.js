// Quiz da turma (RF-28), como no protótipo: uma questão por vez, com a contagem de cada alternativa no painel
// do professor. A soma de uma questão não passa dos presentes (RN-27): a tela avisa e trava o avanço, e o
// servidor confere de novo. A questão sem respostas fica de fora (não foi aplicada), então não trava nada; só
// Finalizar pede ao menos uma questão com respostas. Sem JavaScript, todas as questões aparecem e o
// formulário funciona igual.
document.querySelectorAll("form[data-quiz]").forEach((formulario) => {
  const questoes = [...formulario.querySelectorAll("[data-questao]")];
  const contagens = [...formulario.querySelectorAll("[data-contagem]")];
  const pontos = [...formulario.querySelectorAll(".quiz-dots span")];
  const numero = formulario.querySelector("[data-numero]");
  const presentes = formulario.querySelector("[data-presentes]");
  const erroSoma = formulario.querySelector("[data-erro-soma]");
  const anterior = formulario.querySelector("[data-anterior]");
  const proxima = formulario.querySelector("[data-proxima]");
  const finalizar = formulario.querySelector("[data-finalizar]");
  let atual = Math.min(Math.max(Number(formulario.dataset.atual) || 1, 1), questoes.length);

  const inteiro = (campo) => {
    const valor = Number(campo.value);
    return Number.isInteger(valor) && valor >= 0 ? valor : 0;
  };
  const totalDe = (contagem) =>
    [...contagem.querySelectorAll("input")].reduce((soma, campo) => soma + inteiro(campo), 0);

  const limiteAtual = () => (Number(presentes.value) >= 1 ? Number(presentes.value) : null);
  // A posição (a partir de 1) da primeira questão cuja soma passa dos presentes; 0 se nenhuma passa.
  const primeiraInvalida = () => {
    const limite = limiteAtual();
    if (limite === null) return 0;
    return contagens.findIndex((contagem) => totalDe(contagem) > limite) + 1;
  };

  const conferir = () => {
    const limite = limiteAtual();
    const totais = contagens.map(totalDe);
    contagens.forEach((contagem, i) => {
      contagem.querySelector("[data-total]").textContent = totais[i];
      contagem.querySelector("[data-de]").textContent = limite ?? "—";
      contagem.querySelector("[data-total-da-questao]").classList.toggle("invalid", limite !== null && totais[i] > limite);
    });
    const invalida = limite !== null && totais[atual - 1] > limite;
    erroSoma.hidden = !invalida;
    // A questão em zero pode ficar de fora; só a falta dos presentes ou a soma além deles trava o avanço.
    proxima.disabled = limite === null || invalida;
    // Finalizar pede ao menos uma questão aplicada; uma questão anterior além dos presentes é apontada no envio.
    finalizar.disabled = limite === null || invalida || totais.every((total) => total === 0);
  };

  const mostrar = (posicao) => {
    atual = posicao;
    questoes.forEach((questao, i) => { questao.hidden = i !== atual - 1; });
    contagens.forEach((contagem, i) => { contagem.hidden = i !== atual - 1; });
    pontos.forEach((ponto, i) => ponto.classList.toggle("active", i < atual));
    numero.textContent = atual;
    anterior.hidden = atual === 1;
    proxima.hidden = atual === questoes.length;
    finalizar.hidden = atual !== questoes.length;
    conferir();
  };

  formulario.querySelectorAll("[data-passo]").forEach((botao) => {
    botao.hidden = false;
    botao.addEventListener("click", () => {
      const campo = document.getElementById(botao.getAttribute("aria-controls"));
      campo.value = Math.max(0, inteiro(campo) + Number(botao.dataset.passo));
      conferir();
    });
  });
  formulario.addEventListener("input", conferir);
  anterior.addEventListener("click", () => mostrar(atual - 1));
  proxima.addEventListener("click", () => {
    mostrar(atual + 1);
    contagens[atual - 1].querySelector("input").focus();
  });
  // RN-27 em todas as questões, e não só na da tela: se os presentes baixaram depois, a questão anterior que
  // passou do limite abre com o aviso, em vez de o servidor recusar o envio.
  formulario.addEventListener("submit", (evento) => {
    const invalida = primeiraInvalida();
    if (invalida === 0) return;
    evento.preventDefault();
    mostrar(invalida);
    contagens[invalida - 1].querySelector("input").focus();
  });
  // Enter num campo não envia antes da última questão: avança, se puder.
  formulario.addEventListener("keydown", (evento) => {
    if (evento.key !== "Enter" || evento.target.tagName !== "INPUT" || atual === questoes.length) return;
    evento.preventDefault();
    if (!proxima.disabled) proxima.click();
  });

  mostrar(atual);
  formulario.querySelector("#quiz-erro")?.focus();
});
