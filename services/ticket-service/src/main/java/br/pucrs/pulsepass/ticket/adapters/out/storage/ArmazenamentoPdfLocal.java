package br.pucrs.pulsepass.ticket.adapters.out.storage;

import br.pucrs.pulsepass.ticket.application.port.Portas.ArmazenamentoPdf;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * PDFs no volume {@code ticket-pdfs}: grava em arquivo temporário e renomeia de forma atômica, para
 * que uma nova tentativa sobrescreva o mesmo {@code ingressos/{id}.pdf} (documento 3, seção 3.7).
 */
@Component
public class ArmazenamentoPdfLocal implements ArmazenamentoPdf {

  private final Path raiz;

  public ArmazenamentoPdfLocal(@Value("${pulsepass.pdf.diretorio:./dados}") String diretorio) {
    this.raiz = Path.of(diretorio).toAbsolutePath().normalize();
  }

  @Override
  public String gravar(UUID ingressoId, byte[] pdf) {
    String relativo = "ingressos/" + ingressoId + ".pdf";
    Path destino = raiz.resolve(relativo);
    try {
      Files.createDirectories(destino.getParent());
      Path tmp = Files.createTempFile(destino.getParent(), ingressoId.toString(), ".tmp");
      Files.write(tmp, pdf);
      Files.move(tmp, destino, StandardCopyOption.REPLACE_EXISTING,
          StandardCopyOption.ATOMIC_MOVE);
      return relativo;
    } catch (IOException e) {
      throw new UncheckedIOException("Falha ao gravar PDF " + relativo, e);
    }
  }

  @Override
  public byte[] ler(String caminho) {
    Path p = raiz.resolve(caminho).normalize();
    if (!p.startsWith(raiz)) {
      throw new IllegalArgumentException("Caminho fora do diretório de PDFs");
    }
    try {
      return Files.readAllBytes(p);
    } catch (IOException e) {
      throw new UncheckedIOException("PDF não encontrado: " + caminho, e);
    }
  }

  public Path raiz() {
    return raiz;
  }
}
