package br.pucrs.pulsepass.checkout.adapters.in.web;

import br.pucrs.pulsepass.checkout.domain.PrazoEsgotadoException;
import br.pucrs.pulsepass.checkout.domain.TransicaoInvalidaException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Erros de domínio do Checkout em HTTP. */
@RestControllerAdvice
public class CheckoutErros {

  @ExceptionHandler(TransicaoInvalidaException.class)
  ResponseEntity<ProblemDetail> transicao(TransicaoInvalidaException e) {
    ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    pd.setProperty("codigo", "TRANSICAO_INVALIDA");
    return ResponseEntity.status(409).body(pd);
  }

  @ExceptionHandler(PrazoEsgotadoException.class)
  ResponseEntity<ProblemDetail> prazo(PrazoEsgotadoException e) {
    ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    pd.setProperty("codigo", "RESERVA_EXPIRADA");
    return ResponseEntity.status(409).body(pd);
  }
}
