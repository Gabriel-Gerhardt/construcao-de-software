package br.pucrs.pulsepass.realtime.adapters.in.websocket;

import br.pucrs.pulsepass.realtime.domain.Notificacoes;
import java.security.Principal;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

/**
 * STOMP sobre WebSocket em {@code /ws}. O JWT vem no cabeçalho {@code Authorization} do frame
 * CONNECT (navegadores não mandam cabeçalhos no handshake) e é validado com o JWKS do Keycloak.
 * Conexão anônima só pode assinar o mapa de assentos.
 */
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

  private final JwtDecoder decoder;
  private final String[] origens;

  public WebSocketConfig(
      JwtDecoder decoder,
      @Value("${pulsepass.ws.origens:http://localhost:8080,http://localhost:5173}")
          String origens) {
    this.decoder = decoder;
    this.origens = origens.split(",");
  }

  /** Principal com o {@code sub} do token: é a chave do {@code convertAndSendToUser}. */
  public record UsuarioWs(String name) implements Principal {
    @Override
    public String getName() {
      return name;
    }
  }

  @Override
  public void registerStompEndpoints(StompEndpointRegistry registry) {
    registry.addEndpoint("/ws").setAllowedOriginPatterns(origens);
  }

  @Override
  public void configureMessageBroker(MessageBrokerRegistry registry) {
    registry
        .enableSimpleBroker("/topic", "/queue")
        .setHeartbeatValue(new long[] {10000, 10000})
        .setTaskScheduler(agendador());
    registry.setUserDestinationPrefix("/user");
    registry.setApplicationDestinationPrefixes("/app");
  }

  private org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler agendador() {
    var s = new org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler();
    s.setPoolSize(1);
    s.setThreadNamePrefix("ws-heartbeat-");
    s.initialize();
    return s;
  }

  @Override
  public void configureClientInboundChannel(ChannelRegistration registration) {
    registration.interceptors(
        new ChannelInterceptor() {
          @Override
          public Message<?> preSend(Message<?> message, MessageChannel channel) {
            StompHeaderAccessor acc =
                MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
            if (acc == null || acc.getCommand() == null) {
              return message;
            }
            if (acc.getCommand() == StompCommand.CONNECT) {
              List<String> auth = acc.getNativeHeader("Authorization");
              if (auth != null && !auth.isEmpty() && auth.get(0).startsWith("Bearer ")) {
                try {
                  Jwt jwt = decoder.decode(auth.get(0).substring(7));
                  acc.setUser(new UsuarioWs(jwt.getSubject()));
                } catch (JwtException e) {
                  throw new MessageDeliveryException("Token inválido");
                }
              }
            } else if (acc.getCommand() == StompCommand.SUBSCRIBE) {
              if (!Notificacoes.podeAssinar(acc.getDestination(), acc.getUser() != null)) {
                throw new MessageDeliveryException(
                    "Assinatura não permitida: " + acc.getDestination());
              }
            } else if (acc.getCommand() == StompCommand.SEND) {
              throw new MessageDeliveryException("Canal somente leitura");
            }
            return message;
          }
        });
  }
}
