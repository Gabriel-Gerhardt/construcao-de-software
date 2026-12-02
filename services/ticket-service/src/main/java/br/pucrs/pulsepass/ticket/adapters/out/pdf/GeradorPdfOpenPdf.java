package br.pucrs.pulsepass.ticket.adapters.out.pdf;

import br.pucrs.pulsepass.ticket.application.port.Portas.GeradorPdf;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import com.lowagie.text.Chunk;
import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.Image;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.pdf.PdfWriter;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Gera o ingresso em PDF (OpenPDF) com QR Code assinado (ZXing) e carimbo de tempo (US25). */
@Component
public class GeradorPdfOpenPdf implements GeradorPdf {

  private static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");
  private static final DateTimeFormatter DATA =
      DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' HH:mm", Locale.forLanguageTag("pt-BR"))
          .withZone(FUSO);
  private static final DateTimeFormatter CARIMBO =
      DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss.SSS (z)", Locale.forLanguageTag("pt-BR"))
          .withZone(FUSO);

  @Override
  public byte[] gerar(DadosIngresso d) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    Document doc = new Document(PageSize.A5, 36, 36, 36, 36);
    try {
      PdfWriter.getInstance(doc, out);
      doc.addTitle("Ingresso PulsePass " + d.codigo());
      doc.addCreator("PulsePass Ticket Service");
      doc.open();
      Font marca = new Font(Font.HELVETICA, 11, Font.BOLD, new Color(17, 104, 189));
      Font titulo = new Font(Font.HELVETICA, 18, Font.BOLD);
      Font normal = new Font(Font.HELVETICA, 11);
      Font pequeno = new Font(Font.HELVETICA, 8, Font.NORMAL, Color.DARK_GRAY);

      doc.add(new Paragraph("PULSEPASS · INGRESSO", marca));
      doc.add(new Paragraph(d.eventoNome(), titulo));
      if (d.eventoInicio() != null) {
        doc.add(new Paragraph(DATA.format(d.eventoInicio()), normal));
      }
      if (d.local() != null && !d.local().isBlank()) {
        doc.add(new Paragraph(d.local(), normal));
      }
      doc.add(Chunk.NEWLINE);
      doc.add(new Paragraph("Setor / assento: " + d.setorAssento(), normal));
      doc.add(new Paragraph("Titular: " + (d.titular() == null ? "" : d.titular()), normal));
      doc.add(new Paragraph("Código: " + d.codigo(), normal));

      Image qr = Image.getInstance(qrPng(d.qr(), 360));
      qr.scaleAbsolute(200, 200);
      qr.setAlignment(Element.ALIGN_CENTER);
      doc.add(qr);

      Paragraph carimbo =
          new Paragraph(
              "Emitido em " + CARIMBO.format(d.emitidoEm()) + " · UTC " + d.emitidoEm(), pequeno);
      carimbo.setAlignment(Element.ALIGN_CENTER);
      doc.add(carimbo);
      Paragraph aviso =
          new Paragraph(
              "Ingresso de uso único. O QR Code é assinado digitalmente "
                  + "(Ed25519); cópias são recusadas após a primeira leitura.",
              pequeno);
      aviso.setAlignment(Element.ALIGN_CENTER);
      doc.add(aviso);
    } catch (IOException e) {
      throw new IllegalStateException("Falha ao montar o PDF", e);
    } finally {
      doc.close();
    }
    return out.toByteArray();
  }

  /** Renderiza o texto em PNG de QR Code (também usado pela API para exibir na SPA). */
  public static byte[] qrPng(String texto, int tamanho) {
    try {
      BitMatrix m =
          new QRCodeWriter()
              .encode(
                  texto,
                  BarcodeFormat.QR_CODE,
                  tamanho,
                  tamanho,
                  Map.of(
                      EncodeHintType.ERROR_CORRECTION,
                      ErrorCorrectionLevel.M,
                      EncodeHintType.MARGIN,
                      1));
      ByteArrayOutputStream png = new ByteArrayOutputStream();
      MatrixToImageWriter.writeToStream(m, "PNG", png);
      return png.toByteArray();
    } catch (WriterException | IOException e) {
      throw new IllegalStateException("Falha ao gerar QR Code", e);
    }
  }

  static String formatar(Instant i) {
    return CARIMBO.format(i);
  }
}
