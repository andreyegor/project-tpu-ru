import styles from './Modal.module.css'
import type { ReactNode } from "react";
import { useEffect, useEffectEvent, useRef } from 'react';

type ModalProps = {
  isOpen: boolean,
  onClose: () => void,
  children: ReactNode,
  variant?: 'default' | 'transparent' | 'grey100'
  disableDialogRole?: boolean
}

const FOCUSABLE_SELECTOR =
  'button:not([disabled]), [href], input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])'

export function Modal({ isOpen, onClose, children, variant = 'default', disableDialogRole }: ModalProps) {
  const isOverlayClicked = useRef(false);
  const contentRef = useRef<HTMLDivElement>(null);
  const closeOnEscape = useEffectEvent(onClose);
  const manageDialog = variant !== 'transparent' && !disableDialogRole;

  useEffect(() => {
    if (!isOpen || !manageDialog) return;

    const previouslyFocused = document.activeElement as HTMLElement | null;
    const container = contentRef.current;

    const focusTimer = requestAnimationFrame(() => {
      if (!container) return;
      if (!container.contains(document.activeElement)) {
        const firstFocusable = container.querySelector<HTMLElement>(FOCUSABLE_SELECTOR);
        (firstFocusable ?? container).focus();
      }
    });

    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        e.stopPropagation();
        closeOnEscape();
        return;
      }

      if (e.key !== 'Tab' || !container) return;
      const focusable = Array.from(container.querySelectorAll<HTMLElement>(FOCUSABLE_SELECTOR))
        .filter(el => el.offsetParent !== null);
      if (focusable.length === 0) {
        e.preventDefault();
        container.focus();
        return;
      }

      const first = focusable[0];
      const last = focusable[focusable.length - 1];
      const active = document.activeElement;

      if (e.shiftKey) {
        if (active === first || !container.contains(active)) {
          e.preventDefault();
          last.focus();
        }
      } else if (active === last || !container.contains(active)) {
        e.preventDefault();
        first.focus();
      }
    };

    window.addEventListener('keydown', handleKeyDown);
    return () => {
      cancelAnimationFrame(focusTimer);
      window.removeEventListener('keydown', handleKeyDown);
      previouslyFocused?.focus();
    };
  }, [isOpen, manageDialog]);

  if (!isOpen) return null;

  const contentClass = `${styles.content} ${variant === 'transparent' ? styles.transparentContent : ''} ${variant === 'grey100' ? styles.grey100 : ''}`

  return (
    <div 
      className={styles.overlay} 
      onMouseDown={(e) => {
        if (e.target === e.currentTarget) {
          isOverlayClicked.current = true;
        }
      }}
      onMouseUp={(e) => {
        if (isOverlayClicked.current && e.target === e.currentTarget) {
          onClose();
        }
        isOverlayClicked.current = false;
      }}
    >
      <div
        ref={contentRef}
        className={contentClass}
        role={manageDialog ? 'dialog' : undefined}
        aria-modal={manageDialog ? 'true' : undefined}
        tabIndex={manageDialog ? -1 : undefined}
      >
        {children}
      </div>
    </div>
  )
}

Modal.Header = ({title, subtitle}: { title?: string; subtitle?: string }) => (
  <div className={styles.header}>
    <h2 className={styles.title}>{title}</h2>
    {subtitle && <p className={styles.subtitle}>{subtitle}</p>}
  </div>
)

Modal.SpecialBlock = ({ children }: { children: ReactNode }) => (
  <div className={styles.body}>{children}</div>
);

Modal.Body = ({ children }: { children: ReactNode }) => (
  <div className={styles.body}>{children}</div>
);

Modal.Footer = ({ children }: { children: ReactNode }) => (
  <div className={styles.footer}>{children}</div>
);