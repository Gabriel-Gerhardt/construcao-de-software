/** Mensagens amigáveis por código estável devolvido pela API (RNF42). */

const MENSAGENS: Record<string, string> = {
  ASSENTO_INDISPONIVEL: 'Um dos assentos acabou de ser reservado por outra pessoa. Escolha outro.',
  LIMITE_ASSENTOS: 'Você pode reservar no máximo 6 assentos por pedido.',
  RESERVA_EXPIRADA: 'Sua reserva expirou. Os assentos voltaram para a venda.',
  PEDIDO_EXPIRADO: 'Sua reserva expirou. Os assentos voltaram para a venda.',
  PAGAMENTO_RECUSADO: 'Pagamento recusado. Confira o cartão ou use outro.',
  GATEWAY_INDISPONIVEL: 'O meio de pagamento está instável. Tente de novo em instantes.',
  EM_PROCESSAMENTO: 'Seu pagamento ainda está sendo processado.',
  CHAVE_REUTILIZADA_COM_OUTRO_CORPO: 'Esta operação já foi enviada com outros dados. Recarregue a página.',
  LOTE_ESGOTADO: 'Este lote esgotou.',
  LOTE_INDISPONIVEL: 'Este lote não está à venda agora.',
  EVENTO_FECHADO: 'As vendas deste evento estão encerradas.',
  SESSAO_INVALIDA: 'Sua sessão expirou. Entre novamente.',
  PROIBIDO: 'Você não tem permissão para esta ação.',
  NAO_ENCONTRADO: 'Não encontrado.',
  DOCUMENTO_INVALIDO: 'CPF ou CNPJ inválido.',
  LIMITE_TAXA: 'Muitas requisições. Aguarde alguns segundos.',
};

export function mensagemDeErro(codigo: string | undefined, status: number, detalhe?: string): string {
  if (codigo && MENSAGENS[codigo]) return MENSAGENS[codigo];
  if (status === 429) return MENSAGENS.LIMITE_TAXA;
  if (status === 401) return MENSAGENS.SESSAO_INVALIDA;
  if (status === 403) return MENSAGENS.PROIBIDO;
  if (status >= 500) return 'Algo deu errado do nosso lado. Tente novamente.';
  return detalhe || 'Não foi possível concluir a operação.';
}
