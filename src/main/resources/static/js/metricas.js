// Painel de métricas (RF-31): mostra as datas só no período personalizado e desenha os gráficos com o
// Chart.js, a partir de window.dadosDoPainel, que o servidor escreve já com as regras de quem vê o quê.
(function () {
  "use strict";

  var periodo = document.querySelector("[data-periodo]");
  var datas = document.querySelector("[data-periodo-personalizado]");
  if (periodo && datas) {
    periodo.addEventListener("change", function () {
      var personalizado = periodo.value === "personalizado";
      datas.hidden = !personalizado;
      if (personalizado) {
        datas.querySelector("input").focus();
      }
    });
    // As datas escondidas não vão na busca: o período pronto é contado no servidor.
    periodo.form.addEventListener("submit", function () {
      datas.querySelectorAll("input").forEach(function (campo) { campo.disabled = datas.hidden; });
    });
  }

  var dados = window.dadosDoPainel || {};
  if (typeof Chart === "undefined") {
    return;
  }

  var estilo = getComputedStyle(document.documentElement);
  var azul = estilo.getPropertyValue("--blue").trim() || "#1a40ff";
  var amarelo = estilo.getPropertyValue("--yellow").trim() || "#ffcc00";
  var tinta = estilo.getPropertyValue("--ink").trim() || "#1e1e1e";
  var linha = estilo.getPropertyValue("--line").trim() || "#d8def5";
  var apagado = estilo.getPropertyValue("--muted").trim() || "#5d6270";
  var reduzirMovimento = window.matchMedia("(prefers-reduced-motion: reduce)").matches;

  Chart.defaults.font.family = getComputedStyle(document.body).fontFamily;
  Chart.defaults.color = apagado;

  function series(simulacao, controle) {
    return [
      { label: "Simulação", data: simulacao, backgroundColor: azul, borderRadius: 7 },
      { label: "Aula expositiva", data: controle, backgroundColor: amarelo, borderColor: tinta, borderWidth: 1,
        borderRadius: 7 }
    ];
  }

  // O valor em cima de cada barra, como no protótipo; a barra vazia fica sem número.
  function valoresNasBarras(formatar) {
    return {
      id: "valoresNasBarras",
      afterDatasetsDraw: function (grafico) {
        var ctx = grafico.ctx;
        ctx.save();
        ctx.font = "800 11px " + Chart.defaults.font.family;
        ctx.textAlign = "center";
        ctx.textBaseline = "bottom";
        grafico.data.datasets.forEach(function (serie, i) {
          ctx.fillStyle = i === 0 ? azul : tinta;
          grafico.getDatasetMeta(i).data.forEach(function (barra, j) {
            var valor = serie.data[j];
            if (valor) {
              ctx.fillText(formatar(valor), barra.x, barra.y - 4);
            }
          });
        });
        ctx.restore();
      }
    };
  }

  // As duas barras de cada grupo lado a lado, com 38px no máximo, como no protótipo: com poucos grupos, a
  // largura do grupo inteiro afastaria as barras.
  var juntarBarras = {
    id: "juntarBarras",
    beforeUpdate: function (grafico) {
      var largura = grafico.width / Math.max(1, grafico.data.labels.length);
      var fracao = Math.min(0.8, 92 / Math.max(largura, 1));
      grafico.data.datasets.forEach(function (serie) {
        serie.categoryPercentage = fracao;
        serie.barPercentage = 0.82;
      });
    }
  };

  function porcentagem(valor) {
    return valor.toLocaleString("pt-BR", { maximumFractionDigits: 1 }) + "%";
  }

  function opcoes(eixoY, dica) {
    return {
      responsive: true,
      maintainAspectRatio: false,
      layout: { padding: { top: 18 } },
      animation: reduzirMovimento ? false : undefined,
      plugins: {
        legend: { display: false },
        tooltip: { callbacks: { label: dica } }
      },
      scales: {
        x: { grid: { display: false }, ticks: { font: { weight: "bold" } } },
        y: Object.assign({ beginAtZero: true, grid: { color: linha }, border: { display: false } }, eixoY)
      }
    };
  }

  var comparacao = dados.comparacao;
  var telaDaComparacao = document.getElementById("grafico-comparacao");
  if (telaDaComparacao && comparacao && comparacao.rotulos.length) {
    new Chart(telaDaComparacao, {
      type: "bar",
      data: { labels: comparacao.rotulos, datasets: series(comparacao.simulacao, comparacao.controle) },
      plugins: [juntarBarras, valoresNasBarras(porcentagem)],
      options: opcoes(
        { max: 100, ticks: { stepSize: 25, callback: function (valor) { return valor + "%"; } } },
        function (contexto) {
          var valor = contexto.parsed.y;
          return contexto.dataset.label + ": " + (valor === null ? "sem respostas" : porcentagem(valor));
        })
    });
  }

  var engajamento = dados.engajamento;
  var telaDoEngajamento = document.getElementById("grafico-engajamento");
  if (telaDoEngajamento && engajamento) {
    new Chart(telaDoEngajamento, {
      type: "bar",
      data: { labels: ["1", "2", "3", "4", "5"], datasets: series(engajamento.simulacao, engajamento.controle) },
      plugins: [juntarBarras, valoresNasBarras(String)],
      options: opcoes(
        { ticks: { precision: 0 }, grace: "10%", title: { display: true, text: "Sessões" } },
        function (contexto) {
          var n = contexto.parsed.y;
          return contexto.dataset.label + ": " + n + (n === 1 ? " sessão" : " sessões");
        })
    });
  }
})();
