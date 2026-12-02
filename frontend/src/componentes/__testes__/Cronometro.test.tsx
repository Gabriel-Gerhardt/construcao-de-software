import { render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { Cronometro } from '../Cronometro';

describe('Cronometro', () => {
  it('mostra o tempo restante e avisa quando esgota', () => {
    vi.useFakeTimers();
    vi.setSystemTime(new Date('2026-12-02T12:00:00Z'));
    const esgotou = vi.fn();
    render(<Cronometro expiraEm="2026-12-02T12:10:00Z" aoEsgotar={esgotou} />);
    expect(screen.getByRole('timer')).toHaveTextContent('10:00');
    expect(esgotou).not.toHaveBeenCalled();
    vi.useRealTimers();
  });
  it('chama aoEsgotar quando o prazo já passou', () => {
    const esgotou = vi.fn();
    render(<Cronometro expiraEm="2000-01-01T00:00:00Z" aoEsgotar={esgotou} />);
    expect(screen.getByRole('timer')).toHaveTextContent('00:00');
    expect(esgotou).toHaveBeenCalled();
  });
});
