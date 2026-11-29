import { useEffect, useRef } from "react";

const FOCUSABLE = [
  "a[href]", "button:not([disabled])", "input:not([disabled]):not([type=hidden])",
  "select:not([disabled])", "textarea:not([disabled])", "iframe", "[tabindex='0']",
].join(",");

export function useDialogFocus<ElementType extends HTMLElement>(open: boolean, onClose: () => void) {
  const ref = useRef<ElementType>(null);

  useEffect(() => {
    const dialog = ref.current;
    if (!open || !dialog) return;

    const previousFocus = document.activeElement;
    const initialFocus = dialog.querySelector<HTMLElement>("[data-dialog-initial-focus]");
    (initialFocus ?? dialog).focus();

    function handleKey(event: KeyboardEvent) {
      if (event.key === "Escape") {
        event.preventDefault();
        onClose();
        return;
      }
      if (event.key !== "Tab" || !dialog) return;

      const elements = Array.from(dialog.querySelectorAll<HTMLElement>(FOCUSABLE))
        .filter(element => element.tabIndex >= 0 && element.getClientRects().length);
      const first = elements[0];
      const last = elements[elements.length - 1];
      const active = document.activeElement;
      if (!first || !last) {
        event.preventDefault();
        dialog.focus();
      } else if (active === dialog || !dialog.contains(active) ||
                 active === (event.shiftKey ? first : last)) {
        event.preventDefault();
        (event.shiftKey ? last : first).focus();
      }
    }

    document.addEventListener("keydown", handleKey);
    return () => {
      document.removeEventListener("keydown", handleKey);
      if (previousFocus instanceof HTMLElement && previousFocus.isConnected) {
        previousFocus.focus();
      }
    };
  }, [onClose, open]);

  return ref;
}
