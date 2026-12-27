import { useEffect, useRef } from 'react';

export interface UseIdleLogoutOptions {
  enabled: boolean;
  timeoutMinutes: number;
  onIdle: () => void | Promise<void>;
}

const ACTIVITY_EVENTS: Array<keyof WindowEventMap> = [
  'mousemove',
  'mousedown',
  'keydown',
  'scroll',
  'touchstart',
  'click',
];

/**
 * Triggers {@code onIdle} after {@code timeoutMinutes} of user inactivity.
 * Resets the countdown on pointer, keyboard, touch, or scroll activity.
 */
export function useIdleLogout({ enabled, timeoutMinutes, onIdle }: UseIdleLogoutOptions): void {
  const onIdleRef = useRef(onIdle);
  onIdleRef.current = onIdle;

  useEffect(() => {
    if (!enabled) {
      return;
    }

    const timeoutMs = Math.max(1, timeoutMinutes) * 60 * 1000;
    let timerId: number | null = null;
    let lastResetMs = 0;

    const scheduleTimer = () => {
      if (timerId !== null) {
        window.clearTimeout(timerId);
      }
      timerId = window.setTimeout(() => {
        void onIdleRef.current();
      }, timeoutMs);
    };

    const handleActivity = () => {
      const now = Date.now();
      if (now - lastResetMs < 1000) {
        return;
      }
      lastResetMs = now;
      scheduleTimer();
    };

    scheduleTimer();

    for (const evt of ACTIVITY_EVENTS) {
      window.addEventListener(evt, handleActivity, { passive: true });
    }

    return () => {
      if (timerId !== null) {
        window.clearTimeout(timerId);
      }
      for (const evt of ACTIVITY_EVENTS) {
        window.removeEventListener(evt, handleActivity);
      }
    };
  }, [enabled, timeoutMinutes]);
}
