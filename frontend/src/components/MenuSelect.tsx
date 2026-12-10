import { useEffect, useId, useRef, useState, type KeyboardEvent } from "react";

export type MenuOption = { value: string; label: string };

export function MenuSelect({ value, options, onChange, ariaLabel, disabled = false }: {
    value: string; options: MenuOption[]; onChange: (value: string) => void; ariaLabel: string; disabled?: boolean;
}) {
    const [open, setOpen] = useState(false);
    const root = useRef<HTMLDivElement>(null);
    const list = useRef<HTMLDivElement>(null);
    const trigger = useRef<HTMLButtonElement>(null);
    const listId = useId();
    const selected = options.find(option => option.value === value);

    useEffect(() => {
        if (!open) return;
        const activeOption = list.current?.querySelector<HTMLButtonElement>('[aria-selected="true"]')
            ?? list.current?.querySelector<HTMLButtonElement>('[role="option"]');
        activeOption?.focus({ preventScroll: true });
        activeOption?.scrollIntoView({ block: "nearest" });
        const closeOutside = (event: PointerEvent) => {
            if (!root.current?.contains(event.target as Node)) setOpen(false);
        };
        document.addEventListener("pointerdown", closeOutside);
        return () => document.removeEventListener("pointerdown", closeOutside);
    }, [open]);

    function closeAndFocusTrigger() {
        setOpen(false);
        trigger.current?.focus();
    }

    function navigateOptions(event: KeyboardEvent<HTMLDivElement>) {
        if (event.key === "Escape") {
            event.preventDefault();
            event.stopPropagation();
            closeAndFocusTrigger();
            return;
        }
        if (!["ArrowDown", "ArrowUp", "Home", "End"].includes(event.key)) return;
        event.preventDefault();
        const buttons = [...event.currentTarget.querySelectorAll<HTMLButtonElement>('[role="option"]')];
        const current = buttons.indexOf(document.activeElement as HTMLButtonElement);
        const last = buttons.length - 1;
        const next = event.key === "Home" ? 0 : event.key === "End" ? last
            : event.key === "ArrowUp" ? Math.max(0, current - 1) : Math.min(last, current + 1);
        buttons[next]?.focus();
    }

    return <div className="menu-select" ref={root} onBlur={event => {
        if (!event.currentTarget.contains(event.relatedTarget)) setOpen(false);
    }}>
        <button type="button" ref={trigger} className="menu-select-trigger"
            aria-label={`${ariaLabel}: ${selected?.label ?? "Choose"}`}
            aria-expanded={open} aria-haspopup="listbox" aria-controls={open ? listId : undefined}
            disabled={disabled} onClick={() => setOpen(!open)} onKeyDown={event => {
                if (event.key === "ArrowDown" || event.key === "ArrowUp") {
                    event.preventDefault();
                    setOpen(true);
                }
            }}>
            <span>{selected?.label ?? "Choose"}</span><span className="menu-select-dots" aria-hidden="true">•••</span>
        </button>
        {open && <div className="menu-select-options" id={listId} ref={list} role="listbox"
            aria-label={ariaLabel} onKeyDown={navigateOptions}>
            {options.map(option => <button type="button" role="option" tabIndex={-1} aria-selected={option.value === value}
                key={option.value} onClick={() => { onChange(option.value); closeAndFocusTrigger(); }}>
                <span>{option.label}</span>{option.value === value && <span aria-hidden="true">✓</span>}
            </button>)}
        </div>}
    </div>;
}
