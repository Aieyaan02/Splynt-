import { useEffect, useState, type FormEvent } from "react";
import { Brand, BrandSymbol } from "./Brand";

export function LandingPage({ signedIn, route }: { signedIn: boolean; route: string }) {
    const [busy, setBusy] = useState(false);
    const [sent, setSent] = useState(false);
    const [error, setError] = useState("");
    useEffect(() => {
        if (route === "/contact" || route === "/product") {
            document.getElementById(route.slice(1))?.scrollIntoView();
        } else window.scrollTo(0, 0);
    }, [route]);
    async function contact(event: FormEvent<HTMLFormElement>) {
        event.preventDefault();
        const form = event.currentTarget;
        const data = new FormData(form);
        setBusy(true); setError("");
        try {
            const response = await fetch("/api/public/inquiries", {
                method: "POST", headers: { "Content-Type": "application/json" },
                body: JSON.stringify(Object.fromEntries(data.entries()))
            });
            if (!response.ok) {
                const body = await response.json().catch(() => null);
                throw new Error(body?.message ?? "We couldn't save your request. Please try again.");
            }
            setSent(true); form.reset();
        } catch (failure) { setError(failure instanceof Error ? failure.message : "Please try again."); }
        finally { setBusy(false); }
    }
    return <div className="marketing">
        <a className="skip-link" href="#main-content" onClick={event => { event.preventDefault(); const main = document.getElementById("main-content"); main?.focus(); main?.scrollIntoView(); }}>Skip to content</a>
        <header className="site-header"><Brand /><nav aria-label="Main navigation">
            <a href="#/product">The product</a><a href="#/contact">Let’s talk</a>
            <a className="nav-signin" href={signedIn ? "#/app" : "#/login"}>{signedIn ? "Your workspace" : "Sign in"}<span aria-hidden="true"> ↗</span></a>
        </nav></header>
        <main id="main-content" tabIndex={-1}>
            <section className="landing-hero">
                <div className="hero-ambient" aria-hidden="true"><i /><i /><i /></div>
                <div className="hero-copy"><span className="pill-label"><i /> Built for independent retailers</span>
                    <h1>Know your stock.<br />Plan your next<br /><em>restock.</em></h1>
                    <p>Your shelves have a story. Connect your POS system, see what’s running low, and make your next restock a little simpler.</p>
                    <div className="hero-cta"><a className="button primary" href="#/signup">Create your workspace</a><a className="text-link" href="#/product">Take a closer look <span aria-hidden="true">↓</span></a></div>
                    <div className="hero-fineprint">Your store. Your inventory. One clear view.</div>
                </div>
                <div className="hero-art" aria-label="Illustration of a Splynt inventory overview with sample data">
                    <div className="art-orbit orbit-one" /><div className="art-orbit orbit-two" />
                    <div className="inventory-preview">
                        <div className="preview-top"><svg className="sample-store-logo" width="35" height="35" viewBox="0 0 35 35" fill="none" aria-hidden="true"><rect width="35" height="35" rx="9" fill="#e8eddf" /><path d="M9 16v11h17V16M8 16l3-8h13l3 8M8 16h19M14 27v-7h7v7" stroke="#526346" strokeWidth="1.8" strokeLinejoin="round" /><path d="M14 9l-1 7m8-7 1 7" stroke="#526346" strokeWidth="1.5" /></svg><span>Neighborhood Market<small>Store overview · Sample data</small></span><span className="preview-dots">•••</span></div>
                        <div className="preview-heading"><span>Good morning, Alex.</span><strong>Let’s keep your shelves happy.</strong></div>
                        <div className="preview-stats"><div><span>Products</span><strong>5,810</strong></div><div><span>Need a restock</span><strong className="amber-text">228<span className="tiny-arrow"> ↗</span></strong></div></div>
                        <div className="preview-label">A little attention goes a long way <span>↓</span></div>
                        {[['water', 'Bottled water', 'Beverages', 4, 20], ['🫒', 'Extra virgin olive oil', 'Pantry', 2, 12], ['🍫', 'Dark chocolate 70%', 'Snacks', 6, 24]].map(([emoji, name, category, stock, target]) => <div className="preview-product" key={name}><span className="product-art">{emoji === 'water' ? <svg width="24" height="34" viewBox="0 0 24 34" fill="none" role="img" aria-label="Water bottle"><rect x="8" y="1" width="8" height="5" rx="1.5" fill="#447ba2" /><path d="M9 6v4l-4 5v15a3 3 0 0 0 3 3h8a3 3 0 0 0 3-3V15l-4-5V6Z" fill="#d3eef4" stroke="#6aabba" strokeWidth="1.3" /><path d="M6 17h12v9H6Z" fill="#80b7d4" /><path d="M9 19h6m-6 3h6" stroke="white" strokeWidth="1.5" strokeLinecap="round" /><path d="M8 28v2" stroke="white" strokeWidth="2" strokeLinecap="round" /></svg> : emoji}</span><div><strong>{name}</strong><small>{category}</small></div><span className="preview-stock">{stock} left<small>Target {target}</small></span></div>)}
                        <div className="preview-bottom"><span className="status-dot" /> Inventory synced <span>✓</span></div>
                    </div>
                    <a className="floating-note" href="#/product"><span aria-hidden="true">↗</span><div><strong>Less guesswork.</strong><small>More room to grow.</small></div></a>
                    <span className="art-caption">A calmer way to run your store.</span>
                </div>
            </section>
            <div className="promise-strip"><span>Made for the stores that make a neighborhood.</span><div>Corner shops <i /> Specialty retail <i /> Independent grocers</div></div>
            <section className="product-section" id="product">
                <div className="section-intro"><span className="overline">YOUR NEXT MOVE, MADE CLEAR</span><h2>Know your stock.<br /><em>Find your focus.</em></h2><p>You have enough to keep track of — Splynt brings the important inventory details together, so you can get back to your customers.</p></div>
                <div className="feature-grid">
                    <article className="feature-card feature-green"><span className="feature-number">01 / CONNECT</span><div className="connection-graphic"><span className="connection-logo"><BrandSymbol /></span><span className="connection-line">············</span><span className="clover-word">POS</span></div><h3>Your inventory, brought together.</h3><p>Authorize your POS system and bring its tracked inventory into your own workspace. Check the last successful refresh or request a new sync.</p></article>
                    <article className="feature-card feature-cream"><span className="feature-number">02 / PRIORITIZE</span><div className="stock-graphic"><span>Oat milk <b>4 left</b></span><div><i /></div><small>Below your reorder level of 8</small></div><h3>Catch the low-stock moments.</h3><p>See products that need attention, with reorder quantities based on the stock targets you choose.</p></article>
                    <article className="feature-card feature-lilac"><span className="feature-number">03 / UNDERSTAND</span><div className="history-graphic"><span>↗ <b>Restock</b><em>+24</em></span><span>↙ <b>Sale</b><em>−2</em></span><span>⇄ <b>POS adjustment</b><em>−1</em></span></div><h3>Keep the bigger picture.</h3><p>Maintain a record of inventory changes and keep each store’s products in its own workspace.</p></article>
                </div>
            </section>
            <section className="steps-section"><div><span className="overline">A SIMPLE START</span><h2>From connected<br />to <em>in control.</em></h2><a className="text-link" href="#/signup">Let’s set up your store ↗</a></div><ol>{[['Make yourself at home', 'Create your account and tell us about your business and first store.'], ['Connect your POS system', 'Securely authorize access with your POS provider. Your credentials stay on the server.'], ['See what needs attention', 'After your first import, explore your catalog and set the stock levels that work for you.']].map(([title, body], index) => <li key={title}><span>0{index + 1}</span><div><h3>{title}</h3><p>{body}</p></div></li>)}</ol></section>
            <section className="future-note"><span className="pill-label">On the horizon</span><h2>Better decisions start<br />with better information.</h2><p>We’re building toward sales insights that account for timing, season, and store location. Inventory visibility is the first step. We’ll clearly show what’s supported by your data as those tools become available.</p></section>
            <section className="contact-section" id="contact"><div><span className="overline">LET’S TALK SHOP</span><h2>Tell us about<br /><em>your store.</em></h2><p>Want a walkthrough, have a question, or see something we could do better? Leave a note for the Splynt team.</p><span className="contact-aside">Built around real stores.<br />Shaped by conversations like yours.</span></div>
                <form className="contact-form form-stack" onSubmit={contact}>
                    {sent ? <div className="contact-success" role="status"><span>✓</span><h3>Your note has been saved.</h3><p>Your inquiry is stored for follow-up. This confirmation does not mean an email notification has been delivered.</p><button className="button secondary" type="button" onClick={() => setSent(false)}>Send another note</button></div> : <>
                    <div className="form-grid two-columns"><label>Your name<input name="name" autoComplete="name" maxLength={120} required placeholder="Alex Taylor" /></label><label>Work email<input name="email" type="email" autoComplete="email" maxLength={255} required placeholder="alex@yourstore.com" /></label></div>
                    <label>Business name <span className="optional">(optional)</span><input name="business" autoComplete="organization" maxLength={150} placeholder="Your shop, your story" /></label>
                    <label>How can we help?<textarea name="message" rows={4} minLength={10} maxLength={3000} required placeholder="I'd love to see how Splynt could help our store…" /></label>
                    <div className="honeypot" aria-hidden="true"><label>Website<input name="website" tabIndex={-1} autoComplete="off" /></label></div>
                    <small>We’ll use these details to respond to your request. Please don’t include passwords or payment details.</small>
                    {error && <p role="alert" className="message error-message">{error}</p>}
                    <button className="button primary" disabled={busy}>{busy ? "Sending your note…" : "Send your note ↗"}</button>
                    </>}
                </form>
            </section>
        </main>
        <footer className="site-footer"><Brand /><p>A little more clarity for independent retail.</p><span>© {new Date().getFullYear()} Splynt</span><a href="/support.html">Support ↗</a><a href="/privacy.html">Privacy policy</a><a href="/eula.html">Terms of use</a></footer>
    </div>;
}
