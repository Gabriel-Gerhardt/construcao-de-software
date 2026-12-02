#!/usr/bin/env python3
"""Smoke test ponta a ponta do PulsePass contra o Docker Compose em execução.

Percorre, pela borda pública (nginx -> gateway), o fluxo principal do produto:
  1. login real no Keycloak pelo BFF (operador, organizador e cliente);
  2. organizador cria evento, setor numerado e lote, vincula o operador e publica;
  3. catálogo público lista o evento;
  4. cliente cria pedido com Idempotency-Key (e repete a chamada: mesmo pedido);
  5. segundo pedido para o mesmo assento é recusado (zero overselling);
  6. cliente paga; pedido chega a PAGO; ingresso emitido e PDF baixado (%PDF-);
  7. operador consulta o ingresso pelo código na portaria;
  8. painel do organizador responde.

Uso:  DEMO_SENHA=... python scripts/smoke.py [--base http://localhost:8080]
Só usa a biblioteca padrão. A senha vem do ambiente; nada é gravado em disco.
"""
from __future__ import annotations

import argparse
import html
import http.cookiejar
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
from datetime import datetime, timedelta, timezone


class PoliticaLocalhost(http.cookiejar.DefaultCookiePolicy):
    """Como os navegadores, trata http://localhost como contexto seguro: envia cookies
    marcados Secure (o Keycloak marca AUTH_SESSION_ID assim) apenas para localhost."""

    def return_ok_secure(self, cookie, request):
        host = urllib.parse.urlparse(request.get_full_url()).hostname
        return host in ("localhost", "127.0.0.1") or super().return_ok_secure(cookie, request)


class Cliente:
    """Sessão HTTP com cookies próprios (um navegador por usuário)."""

    def __init__(self, base: str):
        self.base = base.rstrip("/")
        self.jar = http.cookiejar.CookieJar(PoliticaLocalhost())
        self.http = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(self.jar))
        self.token: str | None = None

    def pedir(self, metodo, caminho, corpo=None, cabecalhos=None, bruto=False):
        url = caminho if caminho.startswith("http") else self.base + caminho
        dados = None
        h = dict(cabecalhos or {})
        if isinstance(corpo, (dict, list)):
            dados = json.dumps(corpo).encode()
            h["Content-Type"] = "application/json"
        elif isinstance(corpo, bytes):
            dados = corpo
        if self.token and "/auth/" not in url and "/realms/" not in url:
            h["Authorization"] = "Bearer " + self.token
        req = urllib.request.Request(url, data=dados, method=metodo, headers=h)
        try:
            with self.http.open(req, timeout=30) as r:
                conteudo = r.read()
                return r.status, (conteudo if bruto else _json(conteudo))
        except urllib.error.HTTPError as e:
            return e.code, _json(e.read())

    def login(self, usuario: str, senha: str):
        status, pagina = self.pedir("GET", "/auth/login", bruto=True)
        texto = pagina.decode("utf-8", "replace") if isinstance(pagina, bytes) else str(pagina)
        m = re.search(r'<form[^>]*id="kc-form-login"[^>]*action="([^"]+)"', texto)
        if not m:
            raise SystemExit(f"formulário do Keycloak não encontrado (HTTP {status})")
        corpo = urllib.parse.urlencode(
            {"username": usuario, "password": senha, "credentialId": ""}).encode()
        self.pedir("POST", html.unescape(m.group(1)), corpo,
                   {"Content-Type": "application/x-www-form-urlencoded"}, bruto=True)
        status, r = self.pedir("POST", "/auth/refresh", cabecalhos={"X-Requested-With": "smoke"})
        if status != 200:
            raise SystemExit(f"login de {usuario} falhou: refresh HTTP {status} {r}")
        self.token = r["accessToken"]
        return r["usuario"]


def _json(b: bytes):
    try:
        return json.loads(b) if b else None
    except ValueError:
        return b


passos = 0


def ok(cond: bool, msg: str, detalhe=None):
    global passos
    if not cond:
        print(f"FALHOU  {msg}  {detalhe if detalhe is not None else ''}")
        sys.exit(1)
    passos += 1
    print(f"ok      {msg}")


def esperar(func, segundos=60, msg="condição"):
    fim = time.time() + segundos
    while time.time() < fim:
        v = func()
        if v:
            return v
        time.sleep(1)
    ok(False, f"tempo esgotado esperando {msg}")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--base", default=os.environ.get("BASE_URL", "http://localhost:8080"))
    a = ap.parse_args()
    senha = os.environ.get("DEMO_SENHA")
    if not senha:
        raise SystemExit("defina DEMO_SENHA (a mesma do .env usado no docker compose)")

    oper, org, cli = Cliente(a.base), Cliente(a.base), Cliente(a.base)
    u = oper.login("operador@pulsepass.local", senha)
    ok("OPERADOR" in u.get("papeis", []), "login do operador (Keycloak + BFF)", u)
    u = org.login("organizador@pulsepass.local", senha)
    ok("ORGANIZADOR" in u.get("papeis", []), "login do organizador", u)
    u = cli.login("cliente@pulsepass.local", senha)
    ok("CLIENTE" in u.get("papeis", []), "login do cliente", u)

    agora = datetime.now(timezone.utc)
    iso = lambda d: d.isoformat().replace("+00:00", "Z")
    nome = f"Smoke {agora:%H%M%S}"
    s, r = org.pedir("POST", "/api/organizador/eventos", {
        "nome": nome, "descricao": "evento do smoke test", "localNome": "Arena",
        "cidade": "Porto Alegre", "categoria": "Show", "inicio": iso(agora + timedelta(days=30))})
    ok(s == 201, "organizador cria evento", r)
    ev = r["id"]
    s, r = org.pedir("POST", f"/api/organizador/eventos/{ev}/setores", {
        "nome": "Plateia", "tipo": "NUMERADO", "fileiras": 2, "assentosPorFileira": 5,
        "capacidade": 0})
    ok(s == 201, "organizador cria setor numerado 2x5", r)
    setor = r["id"]
    s, r = org.pedir("POST", f"/api/organizador/eventos/{ev}/lotes", {
        "setorId": setor, "nome": "Lote 1", "precoCentavos": 15000, "quantidade": 10,
        "vendeDe": iso(agora - timedelta(minutes=5)), "vendeAte": iso(agora + timedelta(days=29))})
    ok(s == 201, "organizador cria lote", r)
    s, ops = org.pedir("GET", "/api/organizador/operadores")
    ok(s == 200 and any(o.get("email") == "operador@pulsepass.local" or "Olga" in str(o)
                        for o in ops), "lista de operadores vem do IAM", ops)
    op = next(o for o in ops if "Olga" in str(o) or o.get("email") == "operador@pulsepass.local")
    s, r = org.pedir("PUT", f"/api/organizador/eventos/{ev}/operadores",
                     {"operadores": [{"id": op["id"], "nome": op.get("nome", "Olga")}]})
    ok(s == 204, "organizador vincula operador", r)
    s, r = org.pedir("POST", f"/api/organizador/eventos/{ev}/publicacao")
    ok(s == 204, "organizador publica o evento", r)

    s, lista = cli.pedir("GET", "/api/eventos")
    ok(s == 200 and any(e["id"] == ev for e in lista), "catálogo público lista o evento")
    s, mapa = cli.pedir("GET", f"/api/eventos/{ev}/setores/{setor}/assentos")
    ok(s == 200 and len(mapa) == 10, "mapa de assentos com 10 lugares", mapa)
    assento = mapa[0]["id"]

    chave = str(uuid.uuid4())
    corpo = {"eventoId": ev, "assentos": [assento]}
    s, p1 = cli.pedir("POST", "/api/pedidos", corpo, {"Idempotency-Key": chave})
    ok(s == 201 and p1["estado"] == "RESERVADO", "pedido criado e assento reservado", p1)
    s, p2 = cli.pedir("POST", "/api/pedidos", corpo, {"Idempotency-Key": chave})
    ok(s in (200, 201) and p2["id"] == p1["id"], "mesma Idempotency-Key devolve o mesmo pedido", p2)
    s, p3 = cli.pedir("POST", "/api/pedidos", corpo, {"Idempotency-Key": str(uuid.uuid4())})
    ok(s == 409, "outro pedido para o mesmo assento é recusado (409)", (s, p3))
    s, mapa = cli.pedir("GET", f"/api/eventos/{ev}/setores/{setor}/assentos")
    ok(next(x for x in mapa if x["id"] == assento)["estado"] == "RESERVADO",
       "mapa mostra o assento RESERVADO")

    s, r = cli.pedir("POST", f"/api/pedidos/{p1['id']}/pagamento", {"cartaoFinal": "4242"})
    ok(s == 400, "pagamento sem Idempotency-Key é rejeitado (400)", (s, r))
    chave_pg = str(uuid.uuid4())
    s, r = cli.pedir("POST", f"/api/pedidos/{p1['id']}/pagamento", {"cartaoFinal": "4242"},
                     {"Idempotency-Key": chave_pg})
    ok(s in (200, 202), "pagamento solicitado", r)
    s, r2 = cli.pedir("POST", f"/api/pedidos/{p1['id']}/pagamento", {"cartaoFinal": "4242"},
                      {"Idempotency-Key": chave_pg})
    ok(s in (200, 202) and r2["id"] == r["id"], "repetir o pagamento com a mesma chave é seguro",
       (s, r2))

    def pago():
        _, p = cli.pedir("GET", f"/api/pedidos/{p1['id']}")
        return p if p and p.get("estado") == "PAGO" else None

    esperar(pago, 60, "pedido PAGO")
    ok(True, "pedido chegou a PAGO")

    def ingresso():
        _, l = cli.pedir("GET", "/api/ingressos")
        return next((i for i in (l or []) if i["pedidoId"] == p1["id"] and i["pdfDisponivel"]),
                    None)

    ing = esperar(ingresso, 90, "ingresso com PDF")
    ok(bool(ing["codigo"]), f"ingresso emitido ({ing['codigo']})")
    s, pdf = cli.pedir("GET", f"/api/ingressos/{ing['id']}/pdf", bruto=True)
    ok(s == 200 and pdf[:5] == b"%PDF-", "PDF do ingresso baixado (%PDF-)")
    s, _ = org.pedir("GET", f"/api/ingressos/{ing['id']}/pdf", bruto=True)
    ok(s == 403, "outro usuário não baixa o PDF (403)", s)

    s, r = oper.pedir("GET", f"/api/operador/ingressos?codigo={ing['codigo']}")
    ok(s == 200 and r["id"] == ing["id"], "operador vinculado consulta o ingresso na portaria", r)

    s, r = org.pedir("GET", f"/api/organizador/eventos/{ev}/painel")
    ok(s == 200, "painel do evento (telemetria) responde", r)

    print(f"\nSMOKE OK: {passos} verificações")


if __name__ == "__main__":
    main()
