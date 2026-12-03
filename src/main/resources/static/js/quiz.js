// Quiz da turma (RF-28), como no protótipo: uma questão por vez, com a contagem de cada alternativa no painel
// do professor. A soma de uma questão não passa dos presentes (RN-27): a tela avisa e trava o avanço, e o
// servidor confere de novo. Sem JavaScript, todas as questões aparecem e o formulário funciona igual.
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

  const conferir = () => {
    const limite = Number(presentes.value) >= 1 ? Number(presentes.value) : null;
    contagens.forEach((contagem) => {
      const total = totalDe(contagem);
      contagem.querySelector("[data-total]").textContent = total;
      contagem.querySelector("[data-de]").textContent = limite ?? "—";
      contagem.querySelector("[data-total-da-questao]").classList.toggle("invalid", limite !== null && total > limite);
    });
    const total = totalDe(contagens[atual - 1]);
    const invalida = limite !== null && total > limite;
    erroSoma.hidden = !invalida;
    // Como no protótipo: só avança com os presentes, alguma resposta e a soma dentro dos presentes.
    const bloqueada = limite === null || invalida || total === 0;
    proxima.disabled = bloqueada;
    finalizar.disabled = bloqueada;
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
  // Enter num campo não envia antes da última questão: avança, se puder.
  formulario.addEventListener("keydown", (evento) => {
    if (evento.key !== "Enter" || evento.target.tagName !== "INPUT" || atual === questoes.length) return;
    evento.preventDefault();
    if (!proxima.disabled) proxima.click();
  });

  mostrar(atual);
  formulario.querySelector("#quiz-erro")?.focus();
});
