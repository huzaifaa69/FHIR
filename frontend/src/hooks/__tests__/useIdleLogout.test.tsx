import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { render, fireEvent } from '@testing-library/react';
import React from 'react';
import { useIdleLogout } from '../useIdleLogout';

const IdleHarness: React.FC<{ enabled: boolean; timeoutMinutes: number; onIdle: () => void }> = ({
  enabled,
  timeoutMinutes,
  onIdle,
}) => {
  useIdleLogout({ enabled, timeoutMinutes, onIdle });
  return <div>Active Session</div>;
};

describe('useIdleLogout', () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('logs out after configured idle timeout minutes', () => {
    const onIdle = vi.fn();
    render(<IdleHarness enabled={true} timeoutMinutes={15} onIdle={onIdle} />);

    vi.advanceTimersByTime(14 * 60 * 1000);
    expect(onIdle).not.toHaveBeenCalled();

    vi.advanceTimersByTime(60 * 1000);
    expect(onIdle).toHaveBeenCalledTimes(1);
  });

  it('resets the idle timer on user activity', () => {
    const onIdle = vi.fn();
    render(<IdleHarness enabled={true} timeoutMinutes={15} onIdle={onIdle} />);

    vi.advanceTimersByTime(10 * 60 * 1000);
    fireEvent.keyDown(window, { key: 'a' });

    vi.advanceTimersByTime(10 * 60 * 1000);
    expect(onIdle).not.toHaveBeenCalled();

    vi.advanceTimersByTime(5 * 60 * 1000);
    expect(onIdle).toHaveBeenCalledTimes(1);
  });

  it('does not trigger when disabled', () => {
    const onIdle = vi.fn();
    render(<IdleHarness enabled={false} timeoutMinutes={1} onIdle={onIdle} />);

    vi.advanceTimersByTime(5 * 60 * 1000);
    expect(onIdle).not.toHaveBeenCalled();
  });
});
