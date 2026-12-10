import { useState } from "react";
import { ApiRequestError, request, type PlatformUser } from "./monitoringClient";

type Action = "SUSPEND" | "BAN" | "RESTORE" | "DELETE";
const labels: Record<Action, string> = { SUSPEND: "Suspend", BAN: "Ban", RESTORE: "Restore access", DELETE: "Delete account" };

export function AccountModeration({ user, onUpdate }: { user: PlatformUser; onUpdate: () => void }) {
    const [action, setAction] = useState<Action | null>(null);
    const [confirmation, setConfirmation] = useState("");
    const [busy, setBusy] = useState(false);
    const [error, setError] = useState("");
    const choices: Action[] = user.moderationStatus
        ? user.moderationStatus === "SUSPENDED" ? ["RESTORE", "BAN", "DELETE"] : ["RESTORE", "DELETE"]
        : ["SUSPEND", "BAN", "DELETE"];

    async function submit() {
        setBusy(true);
        setError("");
        try {
            await request(`/api/platform/users/${user.id}/moderation`, {
                method: "POST", body: JSON.stringify({ action, confirmation })
            });
            setAction(null);
            setConfirmation("");
            onUpdate();
        } catch (failure) {
            setError(failure instanceof ApiRequestError && failure.status === 409
                ? "This action is unavailable. Administrator accounts are protected. Workspace owners must transfer ownership before account deletion."
                : "Could not update the account.");
        } finally {
            setBusy(false);
        }
    }

    if (!action) return <div className="section-actions">{choices.map(choice =>
        <button key={choice} type="button" className="button secondary compact"
            onClick={() => { setAction(choice); setError(""); }}>{labels[choice]}</button>)}</div>;

    return <form onSubmit={event => { event.preventDefault(); void submit(); }}>
        <p>{labels[action]} for {user.name}?</p>
        {action === "DELETE" && <label>Enter {user.email} to permanently delete this account.
            <input type="email" value={confirmation} onChange={event => setConfirmation(event.target.value)} required />
        </label>}
        {(action === "BAN" || action === "SUSPEND") && <p>This signs the account out and clears its batch assignments.</p>}
        <div className="section-actions">
            <button className="button primary compact" disabled={busy || (action === "DELETE" &&
                confirmation.toLowerCase() !== user.email.toLowerCase())}>Confirm</button>
            <button type="button" className="button secondary compact" disabled={busy}
                onClick={() => { setAction(null); setConfirmation(""); }}>Cancel</button>
        </div>
        {error && <p role="alert">{error}</p>}
    </form>;
}
