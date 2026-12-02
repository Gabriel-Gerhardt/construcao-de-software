/**
 * Cliente STOMP (WebSocket) do Realtime Service (US20, US28). Envia o access token no frame
 * CONNECT; sem login só pode assinar o mapa de assentos. Reconecta sozinho; ao reconectar, a tela
 * recarrega o estado pela API (mensagens perdidas durante a queda não são reenviadas).
 */
import { Client, type IMessage } from '@stomp/stompjs';
import { useEffect, useRef } from 'react';
import { sessaoAtual } from '../api/http';

function urlWs(): string {
  const proto = window.location.protocol === 'https:' ? 'wss' : 'ws';
  return `${proto}://${window.location.host}/ws`;
}

/** Assina um destino enquanto o componente estiver montado. */
export function useAssinatura<T>(
  destino: string | null,
  aoReceber: (msg: T) => void,
  aoReconectar?: () => void,
): void {
  const callback = useRef(aoReceber);
  const reconexao = useRef(aoReconectar);
  callback.current = aoReceber;
  reconexao.current = aoReconectar;

  useEffect(() => {
    if (!destino) return;
    let primeira = true;
    const cliente = new Client({
      brokerURL: urlWs(),
      reconnectDelay: 3000,
      heartbeatIncoming: 10000,
      heartbeatOutgoing: 10000,
      beforeConnect: () => {
        const s = sessaoAtual();
        cliente.connectHeaders = s ? { Authorization: `Bearer ${s.accessToken}` } : {};
      },
      onConnect: () => {
        cliente.subscribe(destino, (m: IMessage) => callback.current(JSON.parse(m.body) as T));
        if (!primeira) reconexao.current?.();
        primeira = false;
      },
    });
    cliente.activate();
    return () => {
      void cliente.deactivate();
    };
  }, [destino]);
}
