package br.pucrs.pulsepass.inventory.adapters.in.web;

import br.pucrs.pulsepass.inventory.domain.RegraVioladaException;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Traduz violações de regra do domínio em respostas HTTP. */
@RestControllerAdvice
public class InventarioErros {

  private static final Set<String> CONFLITOS =
      Set.of("EVENTO_NAO_EDITAVEL", "EVENTO_NAO_PUBLICADO");

  @ExceptionHandler(RegraVioladaException.class)
  ResponseEntity<ProblemDetail> regra(RegraVioladaException e) {
    HttpStatus status =
        CONFLITOS.contains(e.codigo()) ? HttpStatus.CONFLICT : HttpStatus.UNPROCESSABLE_ENTITY;
    ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, e.getMessage());
    pd.setProperty("codigo", e.codigo());
    return ResponseEntity.status(status).body(pd);
  }
}
