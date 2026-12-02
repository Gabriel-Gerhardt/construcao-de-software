// Login pelo BFF (mesmo fluxo do navegador): /auth/login -> formulário do Keycloak ->
// /auth/callback (cookie PP_SESSAO) -> POST /auth/refresh devolve o access token.
// A senha vem de variável de ambiente (DEMO_SENHA); nunca é versionada.
import http from 'k6/http';
import { check, fail } from 'k6';

export const BASE = __ENV.BASE_URL || 'http://localhost:8080';

export function login(usuario, senha) {
  const jar = http.cookieJar();
  const pagina = http.get(`${BASE}/auth/login`, { redirects: 10 });
  const m = pagina.body && pagina.body.match(/<form[^>]*id="kc-form-login"[^>]*action="([^"]+)"/);
  if (!m) fail(`formulário do Keycloak não encontrado (HTTP ${pagina.status})`);
  const acao = m[1].replace(/&amp;/g, '&');
  // O Keycloak marca AUTH_SESSION_ID como Secure; navegadores o enviam para http://localhost,
  // o cookie jar do k6 não. Reenviamos explicitamente os cookies recebidos na página de login.
  const kc = {};
  for (const [nome, lista] of Object.entries(pagina.cookies)) kc[nome] = lista[0].value;
  const r = http.post(acao, { username: usuario, password: senha, credentialId: '' }, { redirects: 10, cookies: kc });
  check(r, { 'login concluído': (x) => x.status < 400 });
  const t = http.post(`${BASE}/auth/refresh`, null, {
    headers: { 'X-Requested-With': 'XMLHttpRequest' },
    jar,
  });
  if (t.status !== 200) fail(`refresh falhou: HTTP ${t.status}`);
  return t.json('accessToken');
}

export function autenticado(token, extra = {}) {
  return { headers: Object.assign({ Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' }, extra) };
}
