/**
 * Navegação para o funil (US36): fila em memória enviada em lote. Usa uma sessão anônima gerada no
 * navegador; nenhum dado pessoal é enviado.
 */
export interface ItemNavegacao {
  tipo: 'EventoVisualizado' | 'CheckoutIniciado';
  eventoId: string;
}

export class FilaTelemetria {
  private fila: ItemNavegacao[] = [];

  constructor(
    private readonly enviar: (lote: ItemNavegacao[]) => void,
    private readonly maximo = 50,
  ) {}

  registrar(item: ItemNavegacao): void {
    this.fila.push(item);
    if (this.fila.length >= this.maximo) this.descarregar();
  }

  descarregar(): void {
    while (this.fila.length > 0) {
      this.enviar(this.fila.splice(0, this.maximo));
    }
  }

  get pendentes(): number {
    return this.fila.length;
  }
}

function sessaoAnonima(): string {
  const chave = 'pulsepass.sessaoAnonima';
  let id = sessionStorage.getItem(chave);
  if (!id) {
    id = crypto.randomUUID();
    sessionStorage.setItem(chave, id);
  }
  return id;
}

export const telemetria = new FilaTelemetria((lote) => {
  const corpo = JSON.stringify({ sessaoAnonima: sessaoAnonima(), origem: 'spa', eventos: lote });
  const blob = new Blob([corpo], { type: 'application/json' });
  if (!navigator.sendBeacon?.('/api/telemetria/eventos', blob)) {
    void fetch('/api/telemetria/eventos', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: corpo,
      keepalive: true,
    }).catch(() => undefined);
  }
});

if (typeof window !== 'undefined') {
  setInterval(() => telemetria.descarregar(), 5000);
  window.addEventListener('pagehide', () => telemetria.descarregar());
}
