// Gera pacote-4/Pacote4_Grupo9.pdf: registro de atualizações, guia, verificação e a
// documentação dos Pacotes 1 e 2 atualizada (pacote-4/documentacao/).
// Uso: cd pacote-4 && npm ci && npm run pdf   (requer Google Chrome; CHROME_PATH opcional)
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { marked } from 'marked';
import { chromium } from 'playwright-core';

const DIR = path.dirname(fileURLToPath(import.meta.url));
const OUT_PDF = path.join(DIR, 'Pacote4_Grupo9.pdf');
const OUT_HTML = path.join(DIR, 'build', 'Pacote4_Grupo9.html');
const FILES = [
  '01-registro-atualizacoes.md',
  '02-guia-execucao.md',
  '03-verificacao-entrega.md',
  'documentacao/pacote-1/01-processo-desenvolvimento-ia.md',
  'documentacao/pacote-1/02-documento-visao.md',
  'documentacao/pacote-1/03-backlog-story-mapping.md',
  'documentacao/pacote-1/04-requisitos-nao-funcionais.md',
  'documentacao/pacote-1/05-mockups-mapa-navegacao.md',
  'documentacao/pacote-2/01-arquitetura-c4.md',
  'documentacao/pacote-2/02-modelo-dados-conceitual.md',
  'documentacao/pacote-2/03-mensageria-kafka.md',
  'documentacao/pacote-2/04-pipeline-desenvolvimento.md',
  'documentacao/pacote-2/05-processo-gcs.md',
];

const esc = (s) => s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
let atual = DIR; // pasta do Markdown em processamento (para resolver imagens relativas)
const renderer = new marked.Renderer();
renderer.code = (code, lang) =>
  lang === 'mermaid'
    ? `<div class="fig${/^%% paisagem/.test(code) ? ' wide' : ''}"><pre class="mermaid">${esc(code)}</pre></div>`
    : `<pre><code>${esc(code)}</code></pre>`;
renderer.link = (href, title, text) =>
  /^https?:/.test(href) ? `<a href="${href}">${text}</a>` : `<span class="rel">${text}</span>`;
renderer.image = (href, title, text) => {
  const arq = path.resolve(atual, href);
  if (!fs.existsSync(arq)) throw new Error(`imagem não encontrada: ${arq}`);
  return `<img class="mock" alt="${text}" src="data:image/png;base64,${fs.readFileSync(arq).toString('base64')}">`;
};
marked.use({ renderer });

const keepCaption = (h) =>
  h.replace(/(<h([234])[^>]*>(?:(?!<\/?h[1-6])[\s\S])*?<\/h\2>)\s*<div class="fig wide">/g, '<div class="fig wide">$1')
   .replace(/(<div class="fig wide">[\s\S]*?<\/pre>)<\/div>\s*(<p><em>Figura[\s\S]*?<\/p>)/g, '$1$2</div>');
const body = FILES.map((f) => {
  atual = path.dirname(path.join(DIR, f));
  return `<section class="doc">${keepCaption(marked.parse(fs.readFileSync(path.join(DIR, f), 'utf8')))}</section>`;
}).join('\n');
const mermaidJs = fs.readFileSync(
  path.join(DIR, 'node_modules', 'mermaid', 'dist', 'mermaid.min.js'), 'utf8');

const html = `<!doctype html><html lang="pt-BR"><head><meta charset="utf-8"><title>Pacote 4 Grupo 9</title>
<style>
@page { size: A4; margin: 15mm 13mm 17mm; }
body { font: 10pt/1.45 "Helvetica Neue", Arial, sans-serif; color:#1a1a1a; }
.capa { height: 255mm; display:flex; flex-direction:column; justify-content:center; text-align:center; page-break-after: always; }
.capa h1 { font-size: 28pt; margin: 10px 0; border: none; } .capa h2 { font-size: 15pt; font-weight: 500; color:#444; border:none; }
.capa .inst { font-size: 11pt; color:#333; } .capa .grp { margin-top: 26mm; font-size: 12pt; }
.sumario { page-break-after: always; } .sumario li { margin: 5px 0; font-size: 11.5pt; }
.doc { page-break-before: always; }
h1 { font-size: 18pt; border-bottom: 2px solid #1f6feb; padding-bottom: 4px; }
h2 { font-size: 13.5pt; margin-top: 18px; color:#0b3d91; } h3 { font-size: 11.3pt; margin-top: 14px; }
h2, h3, h4 { page-break-after: avoid; }
table { border-collapse: collapse; width: 100%; margin: 8px 0; font-size: 8.2pt; }
tr { page-break-inside: avoid; }
th, td { border: 1px solid #bbb; padding: 3px 5px; vertical-align: top; text-align: left; }
th { background: #e8f0fe; }
blockquote { border-left: 4px solid #9cbcf5; margin: 8px 0; padding: 4px 10px; color:#333; background:#f6f9ff; }
pre { background:#f5f5f7; padding: 7px; font-size: 8.2pt; white-space: pre-wrap; word-break: break-word; border-radius: 4px; page-break-inside: avoid; }
.fig { page-break-inside: avoid; text-align:center; margin: 6px 0 12px; }
pre.mermaid { background: none; padding: 0; }
pre.mermaid svg { max-width: 100% !important; max-height: 225mm; height: auto; }
@page paisagem { size: A4 landscape; margin: 12mm 13mm 15mm; }
.fig.wide { page: paisagem; page-break-before: always; page-break-after: always; margin:0; }
.fig.wide pre.mermaid { width: 270mm; height: 160mm; margin: 0 auto; }
.fig.wide h2, .fig.wide h3 { margin: 0 0 2mm; text-align: left; }
.fig.wide p { margin: 3mm 0 0; text-align: left; }
.fig.wide pre.mermaid svg { width: 100% !important; height: 100% !important; max-width: none !important; max-height: none !important; }
img.mock { max-width: 100%; max-height: 200mm; display:block; margin: 6px auto; border: 1px solid #ccc; page-break-inside: avoid; }
code { font-size: 8.4pt; } .rel { font-style: italic; }
</style></head><body>
<div class="capa">
 <div class="inst">Pontifícia Universidade Católica do Rio Grande do Sul · Escola Politécnica</div>
 <div class="inst">46504-04 Construção de Software · Turma 330 · 2026/2</div>
 <div class="inst">Prof. Michael da Costa Mora</div>
 <h1 style="margin-top:28mm">PulsePass</h1>
 <h2>Plataforma Distribuída de Bilhetagem, Reserva e Acesso para Megaeventos</h2>
 <h2><b>Pacote 4: Produto Completo</b></h2>
 <div class="grp"><b>Grupo 9</b><br>Gabriel Gerhardt de Marque<br>Mateus Granja de Andrade Madalosso Tieppo<br>Filipe Tesche Roman</div>
 <div class="inst" style="margin-top:12mm">Repositório: <b>https://github.com/Mateus-Tieppo/construcao-de-software</b></div>
 <div class="inst" style="margin-top:8mm">Porto Alegre, 2 de dezembro de 2026</div>
</div>
<div class="sumario"><h1>Sumário</h1>
<p><b>Parte A: Entrega do Pacote 4</b></p><ol>
<li>Registro de atualizações</li><li>Guia de execução</li><li>Verificação e evidências</li></ol>
<p><b>Parte B: Documentação do Pacote 1 atualizada</b></p><ol>
<li>Processo de desenvolvimento suportado por IA</li><li>Documento de visão</li><li>Backlog e story mapping (estado das histórias)</li><li>Requisitos não funcionais (estado dos RNFs)</li><li>Mockups e mapa de navegação</li></ol>
<p><b>Parte C: Documentação do Pacote 2 atualizada</b></p><ol>
<li>Arquitetura no modelo C4</li><li>Modelo de dados conceitual</li><li>Mensageria Kafka</li><li>Pipeline de desenvolvimento</li><li>Processo de GCS</li></ol>
<p><b>Convenção de rótulos.</b> <b>[Enunciado]</b> marca exigência do professor; <b>[Decisão do grupo, Pacote N]</b> marca escolha registrada e aprovada; <b>[Proposta para revisão do grupo]</b> (inclusive "Pacote 4") marca decisão tomada durante a implementação e ainda não revisada pelo grupo.</p>
<p>As versões originais entregues nos prazos dos Pacotes 1 e 2 continuam em <code>pacote-1/</code> e <code>pacote-2/</code>; ADRs e contratos de eventos estão em <code>pacote-4/documentacao/pacote-2/</code>.</p></div>
${body}
<script>${mermaidJs}</script>
<script>
mermaid.initialize({ startOnLoad:false, theme:'neutral', securityLevel:'loose',
  flowchart:{ useMaxWidth:true, htmlLabels:true, curve:'basis' }, sequence:{ useMaxWidth:true, wrap:true },
  er:{ useMaxWidth:true }, state:{ useMaxWidth:true } });
mermaid.run({ querySelector:'pre.mermaid' })
  .then(() => { document.title = 'READY'; })
  .catch((e) => { document.title = 'ERROR'; document.body.insertAdjacentHTML('afterbegin','<p id="mmerr">MERMAID ERR '+e+'</p>'); });
</script></body></html>`;

fs.mkdirSync(path.dirname(OUT_HTML), { recursive: true });
fs.writeFileSync(OUT_HTML, html);

const launch = process.env.CHROME_PATH ? { executablePath: process.env.CHROME_PATH } : { channel: 'chrome' };
const browser = await chromium.launch({ ...launch, args: ['--no-sandbox'] });
const page = await browser.newPage();
await page.goto('file://' + OUT_HTML);
await page.waitForFunction(() => document.title === 'READY' || document.title === 'ERROR', null, { timeout: 180000 });
if ((await page.title()) === 'ERROR') {
  console.error(await page.textContent('#mmerr'));
  await browser.close();
  process.exit(1);
}
const errs = await page.$$eval('pre.mermaid', (els) => els.filter((e) => !e.querySelector('svg')).length);
if (errs) { console.error(`${errs} diagrama(s) sem SVG`); await browser.close(); process.exit(1); }
await page.pdf({
  path: OUT_PDF, preferCSSPageSize: true, printBackground: true, displayHeaderFooter: true,
  headerTemplate: '<span></span>',
  footerTemplate: '<div style="font-size:7.5pt;color:#666;width:100%;padding:0 13mm;display:flex;justify-content:space-between"><span>PulsePass · Pacote 4 · Grupo 9</span><span><span class="pageNumber"></span> / <span class="totalPages"></span></span></div>',
  margin: { top: '15mm', bottom: '17mm', left: '13mm', right: '13mm' },
});
await browser.close();
console.log('PDF gerado:', OUT_PDF);
