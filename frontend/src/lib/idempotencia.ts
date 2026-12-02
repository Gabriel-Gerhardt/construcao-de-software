/**
 * Idempotency-Key (US22): uma chave por intenção do usuário. Repetir o clique ou a requisição
 * (rede instável) reutiliza a mesma chave; uma nova intenção gera outra.
 */
export function novaChave(): string {
  if (typeof crypto !== 'undefined' && 'randomUUID' in crypto) return crypto.randomUUID();
  // Alternativa para navegadores antigos
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c) => {
    const r = (Math.random() * 16) | 0;
    return (c === 'x' ? r : (r & 0x3) | 0x8).toString(16);
  });
}

/** Guarda a chave por intenção (ex.: "pagar:<pedidoId>") enquanto a operação não termina. */
export class ChavesPorIntencao {
  private readonly chaves = new Map<string, string>();

  obter(intencao: string): string {
    let c = this.chaves.get(intencao);
    if (!c) {
      c = novaChave();
      this.chaves.set(intencao, c);
    }
    return c;
  }

  /** Concluída com resposta definitiva (sucesso ou erro 4xx): a próxima tentativa é nova intenção. */
  concluir(intencao: string): void {
    this.chaves.delete(intencao);
  }
}
