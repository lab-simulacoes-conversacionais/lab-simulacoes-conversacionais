# Provedor de IA falso, compatível com a OpenAI, para gerar tráfego local sem chave e sem custo (issue #121).
# /v1/moderations: nada sinalizado, com 1% de erro 500. /v1/chat/completions: stream SSE em que a primeira palavra
# chega depois de um atraso sorteado (70% entre 0,4 e 1,8 s, 22% entre 1,8 e 2,8 s, 8% entre 3 e 5 s), com 5% de
# erro 500. Os tempos do dashboard vêm desses sorteios, não do provedor de verdade.
# Uso: python3 scripts/observabilidade/provedor-falso.py [porta]   (padrão 8099). Ver trafego-de-aula.py.
import json, random, sys, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

FRASES = [
    "Que bom que vocês perguntaram isso!", "Foi um dia que eu nunca vou esquecer.",
    "Eu estava nervoso, mas confiante no motor.", "O público em Paris aplaudiu muito.",
    "Voar parecia impossível para muita gente naquela época.", "Eu queria provar que dava para decolar sozinho.",
]


def atraso():
    r = random.random()
    if r < 0.70:
        return random.uniform(0.4, 1.8)
    if r < 0.92:
        return random.uniform(1.8, 2.8)
    return random.uniform(3.0, 5.0)


class Provedor(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *args):
        pass

    def corpo(self):
        if self.headers.get("Transfer-Encoding", "").lower() == "chunked":
            dados = b""
            while True:
                tamanho = int(self.rfile.readline().strip().split(b";")[0], 16)
                if tamanho == 0:
                    self.rfile.readline()
                    break
                dados += self.rfile.read(tamanho)
                self.rfile.readline()
            return json.loads(dados or b"{}")
        n = int(self.headers.get("Content-Length", 0))
        return json.loads(self.rfile.read(n) or b"{}")

    def json(self, status, obj):
        b = json.dumps(obj).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(b)))
        self.end_headers()
        self.wfile.write(b)

    def do_POST(self):
        pedido = self.corpo()
        if self.path.endswith("/moderations"):
            if random.random() < 0.01:
                return self.json(500, {"error": {"message": "falha simulada", "type": "server_error"}})
            entradas = pedido.get("input")
            n = len(entradas) if isinstance(entradas, list) else 1
            return self.json(200, {"id": "modr-falso", "model": "omni-moderation-latest",
                                   "results": [{"flagged": False, "categories": {}, "category_scores": {}}] * n})
        if not self.path.endswith("/chat/completions"):
            return self.json(404, {"error": {"message": "nao existe"}})
        modelo = pedido.get("model", "falso")
        if random.random() < 0.05:
            time.sleep(random.uniform(0.3, 1.0))
            return self.json(500, {"error": {"message": "falha simulada", "type": "server_error"}})
        texto = " ".join(random.sample(FRASES, 3))
        if not pedido.get("stream"):
            return self.json(200, {"id": "c", "object": "chat.completion", "created": int(time.time()), "model": modelo,
                                   "choices": [{"index": 0, "message": {"role": "assistant", "content": texto},
                                                "finish_reason": "stop"}],
                                   "usage": {"prompt_tokens": 200, "completion_tokens": 40, "total_tokens": 240}})
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        self.send_header("Connection", "close")
        self.end_headers()
        self.close_connection = True

        def enviar(delta, fim=None, usage=None):
            pedaco = {"id": "c", "object": "chat.completion.chunk", "created": int(time.time()), "model": modelo,
                      "choices": [] if usage else [{"index": 0, "delta": delta, "finish_reason": fim}]}
            if usage:
                pedaco["usage"] = usage
            self.wfile.write(b"data: " + json.dumps(pedaco).encode() + b"\n\n")
            self.wfile.flush()

        time.sleep(atraso())
        enviar({"role": "assistant", "content": ""})
        for palavra in texto.split(" "):
            enviar({"content": palavra + " "})
            time.sleep(0.03)
        enviar({}, fim="stop")
        enviar({}, usage={"prompt_tokens": 200, "completion_tokens": 40, "total_tokens": 240})
        self.wfile.write(b"data: [DONE]\n\n")
        self.wfile.flush()


if __name__ == "__main__":
    porta = int(sys.argv[1]) if len(sys.argv) > 1 else 8099
    ThreadingHTTPServer(("0.0.0.0", porta), Provedor).serve_forever()
