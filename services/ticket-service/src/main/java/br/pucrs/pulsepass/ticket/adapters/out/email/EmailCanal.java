package br.pucrs.pulsepass.ticket.adapters.out.email;

import br.pucrs.pulsepass.ticket.application.port.Portas.CanalNotificacao;
import br.pucrs.pulsepass.ticket.application.port.Portas.Ingresso;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

/** Canal e-mail (SMTP; Mailpit em desenvolvimento) com o PDF anexado e Message-ID estável. */
@Component
public class EmailCanal implements CanalNotificacao {

  private final JavaMailSenderImpl mail;
  private final String remetente;

  public EmailCanal(
      JavaMailSenderImpl mail,
      @Value("${pulsepass.email.remetente:ingressos@pulsepass.local}") String remetente) {
    this.mail = mail;
    this.remetente = remetente;
  }

  @Override
  public String nome() {
    return "EMAIL";
  }

  @Override
  public void enviar(Ingresso i, String eventoNome, byte[] pdf, String messageId) {
    if (i.titularEmail() == null || i.titularEmail().isBlank()) {
      return; // sem e-mail cadastrado: a tela (Realtime) continua avisando
    }
    try {
      MimeMessage msg =
          new MimeMessage(mail.getSession()) {
            @Override
            protected void updateMessageID() throws MessagingException {
              setHeader("Message-ID", messageId);
            }
          };
      MimeMessageHelper h = new MimeMessageHelper(msg, true, "UTF-8");
      h.setFrom(remetente);
      h.setTo(i.titularEmail());
      h.setSubject("Seu ingresso PulsePass: " + eventoNome);
      h.setText(
          """
          Olá, %s!

          Seu pagamento foi confirmado e o ingresso para %s (%s) foi emitido.
          Código do ingresso: %s

          O PDF com o QR Code está anexado. Ele também pode ser baixado em "Meus ingressos".
          """
              .formatted(
                  i.titularNome() == null ? "" : i.titularNome(),
                  eventoNome,
                  i.setorAssento(),
                  i.codigo()));
      h.addAttachment(
          "ingresso-" + i.codigo() + ".pdf", new ByteArrayResource(pdf), "application/pdf");
      mail.send(msg);
    } catch (MessagingException e) {
      throw new IllegalStateException("Falha ao montar e-mail", e);
    }
  }
}
