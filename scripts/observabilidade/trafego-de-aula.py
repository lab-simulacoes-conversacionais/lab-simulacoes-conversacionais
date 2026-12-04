# Gera tráfego de aula para o dashboard do Grafana (issue #121). Abre aulas de simulação em paralelo e manda as
# perguntas pela mesma rota da tela de projeção (POST /sessoes/{id}/perguntas e o canal SSE /resposta), com o
# intervalo de uma turma de verdade (8 a 25 s). Na falha, tenta de novo como o botão da tela, e encerra cada aula no
# fim, mesmo depois de um erro de rede, para a turma não ficar presa com uma aula em andamento (RN-10). Só usa a
# biblioteca padrão do Python.
#
# Uso, com o compose local e o provedor-falso.py rodando (veja docs/ies/observabilidade.md, seção 7):
#   python3 scripts/observabilidade/trafego-de-aula.py [aulas] [perguntas por aula]      (padrão: 3 aulas, 35)
# Variáveis opcionais: LAB_URL (padrão http://127.0.0.1:8080), LAB_EMAIL e LAB_SENHA (padrão a professora de
# exemplo do compose). A professora precisa de um cenário aprovado e de turmas sem aula em andamento.
#
# Use 127.0.0.1, não localhost: no Windows, localhost tenta o IPv6 primeiro, o compose só publica no IPv4, e cada
# conexão perde cerca de 2 s. Como a medição da primeira frase inclui a abertura do canal pelo navegador, esse atraso
# do cliente entraria no dashboard.
import http.cookiejar, os, random, re, sys, threading, time, urllib.error, urllib.parse, urllib.request

BASE = os.environ.get("LAB_URL", "http://127.0.0.1:8080")
EMAIL = os.environ.get("LAB_EMAIL", "professora@lab.local")
SENHA = os.environ.get("LAB_SENHA", "lab-local-2026")
AULAS = int(sys.argv[1]) if len(sys.argv) > 1 else 3
PERGUNTAS_POR_AULA = int(sys.argv[2]) if len(sys.argv) > 2 else 35
PERGUNTAS = ["Como foi o primeiro voo?", "Você teve medo de cair?", "Por que o avião tinha esse nome?",
             "Quem ajudou você a construir o avião?", "Como era a cidade naquela época?",
             "O que você sentiu ao decolar?", "Por que o voo foi importante?", "Quanto tempo durou o voo?",
             "Que motor o avião usava?", "Você voou de novo depois?"]
FIM_DA_RESPOSTA = ("fim", "falha", "bloqueio", "dado-pessoal")


class Falha(Exception):
    """Um problema que impede o roteiro de seguir, com a mensagem para quem rodou."""


class SemRedirecionar(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


def token(html, caminho):
    m = re.search(r'name="_csrf"[^>]*value="([^"]+)"', html) or re.search(r'X-CSRF-TOKEN&quot;:\s*&quot;([^&]+)', html)
    if m is None:
        raise Falha(f"Não achei o token CSRF em {caminho}: a tela mudou ou a sessão do login caiu.")
    return m.group(1)


class Professora:
    def __init__(self):
        jar = http.cookiejar.CookieJar()
        self.seguindo = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(jar))
        self.parado = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(jar), SemRedirecionar)
        html = self.pagina("/login")
        destino = self.postar("/login", {"email": EMAIL, "senha": SENHA, "_csrf": token(html, "/login")})
        # O login que deu certo sempre redireciona; sem redirecionamento, ou de volta ao /login, não entrou.
        if not destino or "/login" in destino:
            raise Falha(f"Não entrou como {EMAIL}: confira LAB_EMAIL e LAB_SENHA.")

    def pagina(self, caminho):
        return self.seguindo.open(BASE + caminho).read().decode("utf-8")

    def postar(self, caminho, campos):
        """Envia um formulário e devolve para onde o servidor redirecionou."""
        try:
            self.parado.open(BASE + caminho, urllib.parse.urlencode(campos).encode())
            return ""
        except urllib.error.HTTPError as e:
            return e.headers.get("Location", "")

    def htmx(self, caminho, campos, csrf):
        pedido = urllib.request.Request(BASE + caminho, urllib.parse.urlencode(campos).encode(),
                                        headers={"X-CSRF-TOKEN": csrf, "HX-Request": "true"})
        self.seguindo.open(pedido).read()

    def ouvir(self, sessao):
        """Abre o canal da resposta, como a tela, e devolve o evento que a encerrou."""
        with self.seguindo.open(BASE + f"/sessoes/{sessao}/resposta", timeout=120) as canal:
            for linha in canal:
                linha = linha.decode("utf-8").strip()
                if linha.startswith("event:") and linha[6:].strip() in FIM_DA_RESPOSTA:
                    return linha[6:].strip()
        return "fechou"


def abrir_aula(professora, turmas, trava):
    """Abre uma aula na primeira turma livre e devolve o id da sessão, ou None."""
    while True:
        with trava:
            if not turmas:
                return None
            turma, cenario = turmas.pop(0)
        html = professora.pagina("/sessoes/nova")
        destino = professora.postar("/sessoes", {"turma": turma, "cenario": cenario, "tipo": "SIMULACAO",
                                                  "_csrf": token(html, "/sessoes/nova")})
        m = re.search(r"/sessoes/(\d+)$", destino)
        if m:
            return m.group(1)


def aula(numero, turmas, trava, resultados):
    try:
        professora = Professora()
        sessao = abrir_aula(professora, turmas, trava)
    except (Falha, OSError) as e:
        print(f"aula {numero}: não abriu ({e})", flush=True)
        return
    if sessao is None:
        print(f"aula {numero}: nenhuma turma livre", flush=True)
        return
    csrf = None
    try:
        csrf = token(professora.pagina(f"/sessoes/{sessao}"), f"/sessoes/{sessao}")
        perguntar(professora, sessao, csrf, resultados)
    except (Falha, OSError) as e:
        # OSError cobre o HTTPError, o URLError, a conexão recusada ou derrubada e o timeout do canal.
        print(f"sessão {sessao}: parou por erro ({e})", flush=True)
        resultados.append("erro")
    finally:
        encerrar(professora, sessao, csrf)


def perguntar(professora, sessao, csrf, resultados):
    for i in range(PERGUNTAS_POR_AULA):
        try:
            professora.htmx(f"/sessoes/{sessao}/perguntas", {"texto": random.choice(PERGUNTAS)}, csrf)
        except urllib.error.HTTPError as e:
            print(f"sessão {sessao}: pergunta recusada ({e.code})", flush=True)
            resultados.append("recusada")
            return
        fim = professora.ouvir(sessao)
        for _ in range(3):
            if fim != "falha":
                break
            time.sleep(random.uniform(2, 5))
            professora.pagina(f"/sessoes/{sessao}/resposta-pendente")
            fim = professora.ouvir(sessao)
        resultados.append(fim)
        print(f"sessão {sessao}, pergunta {i + 1}: {fim}", flush=True)
        time.sleep(random.uniform(8, 25))


def encerrar(professora, sessao, csrf):
    """Encerra a aula; com a aplicação fora do ar, avisa para encerrar à mão."""
    try:
        if csrf is None:
            csrf = token(professora.pagina(f"/sessoes/{sessao}"), f"/sessoes/{sessao}")
        professora.htmx(f"/sessoes/{sessao}/encerrar", {"semRegistro": "true"}, csrf)
    except (Falha, OSError) as e:
        print(f"sessão {sessao}: não encerrou ({e}); encerre pela tela", flush=True)


def main():
    try:
        html = Professora().pagina("/sessoes/nova")
    except Falha as e:
        sys.exit(str(e))
    except OSError as e:
        sys.exit(f"Não alcancei {BASE}: a aplicação está no ar? ({e})")
    turmas = re.findall(r'name="turma"[^>]*value="(\d+)"', html)
    cenarios = re.findall(r'name="cenario"[^>]*value="(\d+)"', html)
    if not turmas or not cenarios:
        sys.exit("A professora precisa de ao menos uma turma e um cenário aprovado.")
    livres = [(turma, cenarios[0]) for turma in turmas]
    trava, resultados = threading.Lock(), []
    inicio = time.time()
    fios = [threading.Thread(target=aula, args=(n + 1, livres, trava, resultados)) for n in range(AULAS)]
    for fio in fios:
        fio.start()
        time.sleep(random.uniform(20, 60))
    for fio in fios:
        fio.join()
    print("resumo:", {r: resultados.count(r) for r in sorted(set(resultados))})
    print(f"período: de {time.strftime('%H:%M', time.localtime(inicio))} a {time.strftime('%H:%M')}")


if __name__ == "__main__":
    main()
