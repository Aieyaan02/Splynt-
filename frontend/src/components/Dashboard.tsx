import { DeliveryInvoices } from "./DeliveryInvoices";
import { RestockRequests } from "./RestockRequests";
import { MenuSelect } from "./MenuSelect";
import { DeletionDialog } from "./DeletionDialog";
import { PasswordDialog } from "./PasswordDialog";
import { StoreSettingsDialog } from "./StoreSettingsDialog";
import { ProductDetailsDialog } from "./ProductDetailsDialog";
import { Brand } from "./Brand";
import { CloverAutoSync } from "./CloverAutoSync";
import {
    useCallback,
    useEffect,
    useMemo,
    useState,
    useRef
} from "react";

import {
    InventoryDialog
} from "./InventoryDialog";

import type {
    InventoryOperation
} from "./InventoryDialog";

import {
    ProductDialog
} from "./ProductDialog";

import {
    accountApi,
    cloverApi,
    clearAccessToken,
    productApi
} from "../lib/api";

import type {
    Account,
    MembershipRole,
    Product,
    StoreSummary
} from "../types";

interface DashboardProps {
    account: Account;
    route: string;
    onAccountChanged: (account: Account) => void;
    onLogout: () => void;
}

interface StoreAccess extends StoreSummary {
    organizationName: string;
    role: MembershipRole;
}

interface InventorySelection {
    product: Product;
    operation: InventoryOperation;
}

export function Dashboard({
    account,
    route,
    onAccountChanged,
    onLogout
}: DashboardProps) {
    const storeAccesses = useMemo<StoreAccess[]>(
        () =>
            account.organizations.flatMap(organization =>
                organization.stores.map(store => ({
                    ...store,
                    organizationName: organization.name,
                    role: organization.role
                }))
            ),
        [account]
    );

    const [accountMenuOpen, setAccountMenuOpen] = useState(false);
    const view = route === "/app/archived" ? "archive" : route === "/app/invoices" ? "invoices" : "overview";
    const openOverview = (section?: string) => {
        if (view === "overview") {
            if (section) scrollToSection(section);
            else window.scrollTo({ top: 0, behavior: "smooth" });
        } else {
            window.location.hash = section ? "/app/low-stock" : "/app";
        }
    };
    useEffect(() => {
        if (route === "/app/low-stock") scrollToSection("low-stock-section");
        else window.scrollTo({ top: 0 });
    }, [route]);

    const [deletionDialogOpen, setDeletionDialogOpen] = useState(false);
    const [passwordDialogOpen, setPasswordDialogOpen] = useState(false);
    const [storeDialog, setStoreDialog] = useState<{ id: number | null } | null>(null);

    const [connectionResult, setConnectionResult] = useState(() =>
        new URLSearchParams(window.location.search).get("clover"));
    const rememberedStoreId = Number(
        new URLSearchParams(window.location.search).get("store")
            ?? sessionStorage.getItem("splynt.storeId")
    );
    useEffect(() => {
        const url = new URL(window.location.href);
        if (url.searchParams.has("clover")) {
            url.searchParams.delete("clover");
            url.searchParams.delete("store");
            window.history.replaceState(null, "", url);
        }
    }, []);

    const initialStore =
        storeAccesses.find(
            store => store.id === rememberedStoreId
        ) ?? storeAccesses[0] ?? null;

    const [selectedStoreId, setSelectedStoreId] =
        useState<number | null>(initialStore?.id ?? null);
    const [posConnected, setPosConnected] = useState<boolean | null>(null);

    const activeStoreId = useRef(selectedStoreId);

    const [products, setProducts] =
        useState<Product[]>([]);
    const [attentionPage, setAttentionPage] = useState(0);
    const [attentionHasMore, setAttentionHasMore] = useState(false);
    const [attentionTotal, setAttentionTotal] = useState(0);
    const [archivedPage, setArchivedPage] = useState(0);
    const [archivedHasMore, setArchivedHasMore] = useState(false);
    const [archivedTotal, setArchivedTotal] = useState(0);

    // Only the bounded attention slice is loaded for recommendations and restock editing.
    const lowStockProducts = products.filter(product => product.lowStock);

    const [archivedProducts, setArchivedProducts] =
        useState<Product[]>([]);

    const [detailProduct, setDetailProduct] = useState<Product | null>(null);
    const [search, setSearch] = useState("");
    const [stockFilter, setStockFilter] = useState("all");
    const [categoryFilter, setCategoryFilter] = useState("");
    const [categoryOptions, setCategoryOptions] = useState<string[]>([]);
    const [categoryPage, setCategoryPage] = useState(0);
    const [categoryHasMore, setCategoryHasMore] = useState(false);
    const [catalogPageNumber, setCatalogPageNumber] = useState(0);
    const [catalog, setCatalog] = useState<import("../types").ProductCatalogPage | null>(null);
    const [catalogLoading, setCatalogLoading] = useState(false);
    const [catalogReload, setCatalogReload] = useState(0);
    const catalogGeneration = useRef(0);
    const requestGeneration = useRef(0);
    const visibleProducts = catalog?.items ?? [];
    const categories = categoryOptions;
    const catalogSummary = catalog?.summary;
    const totalProducts = catalogSummary?.activeProducts ?? 0;
    // Never infer catalog-wide figures from the currently loaded attention page.
    const lowStockCount = catalogSummary?.lowStockProducts ?? 0;
    const stockedProducts = catalogSummary?.stockedProducts ?? 0;
    const unknownStock = catalogSummary?.unknownStockProducts ?? 0;
    const aboveReorderLevel = Math.max(0, totalProducts - lowStockCount - unknownStock);
    const hasImportedProducts = catalogSummary?.hasImportedProducts ?? false;
    const inventoryValue = catalogSummary?.inventoryValue ?? 0;

    const [loading, setLoading] = useState(false);
    const [syncing, setSyncing] = useState(false);
    const [error, setError] = useState("");

    const [productDialogOpen, setProductDialogOpen] =
        useState(false);

    const [inventorySelection, setInventorySelection] =
        useState<InventorySelection | null>(null);

    const [archivingProductId, setArchivingProductId] =
        useState<number | null>(null);

    const [restoringProductId, setRestoringProductId] =
        useState<number | null>(null);

    const selectedStore =
        storeAccesses.find(
            store => store.id === selectedStoreId
        ) ?? null;

    const loadInventory = useCallback(async (reportFailure = false) => {
        if (selectedStoreId === null || activeStoreId.current !== selectedStoreId) {
            return;
        }

        const generation = ++requestGeneration.current;
        setLoading(true);
        setError("");

        try {
            const [attention, archived] = await Promise.all([
                productApi.getAttention(selectedStoreId, 0, 50),
                productApi.getArchived(selectedStoreId, 0, 50)
            ]);

            if (generation !== requestGeneration.current) return;
            setProducts(attention.items);
            setAttentionPage(0);
            setAttentionHasMore(attention.hasMore);
            setAttentionTotal(attention.totalItems);
            setArchivedProducts(archived.items);
            setArchivedPage(0);
            setArchivedHasMore(archived.hasMore);
            setArchivedTotal(archived.totalItems);
            setCatalogReload(value => value + 1);
        } catch (requestError) {
            if (generation === requestGeneration.current) setError(getErrorMessage(requestError));
            if (reportFailure) throw requestError;
        } finally {
            if (generation === requestGeneration.current) setLoading(false);
        }
    }, [selectedStoreId, setArchivedProducts]);

    async function loadMoreAttention() {
        if (selectedStoreId === null || !attentionHasMore) return;
        const nextPage = attentionPage + 1;
        const next = await productApi.getAttention(selectedStoreId, nextPage, 50);
        setProducts(current => [...current, ...next.items]);
        setAttentionPage(nextPage);
        setAttentionHasMore(next.hasMore);
        setAttentionTotal(next.totalItems);
    }

    async function loadMoreArchived() {
        if (selectedStoreId === null || !archivedHasMore) return;
        const nextPage = archivedPage + 1;
        const next = await productApi.getArchived(selectedStoreId, nextPage, 50);
        setArchivedProducts(current => [...current, ...next.items]);
        setArchivedPage(nextPage);
        setArchivedHasMore(next.hasMore);
        setArchivedTotal(next.totalItems);
    }

    useEffect(() => {
        if (selectedStoreId === null) return;
        const generation = ++catalogGeneration.current;
        const timer = window.setTimeout(() => {
            setCatalogLoading(true);
            void productApi.getCatalog(selectedStoreId, {
                page: catalogPageNumber, size: 50, query: search,
                stock: stockFilter, category: categoryFilter
            }).then(result => {
                if (generation === catalogGeneration.current) {
                    setCatalog(result);
                    setCategoryOptions(result.categories);
                    setCategoryPage(0);
                    setCategoryHasMore(result.categoriesHasMore);
                    if (result.totalPages > 0 && catalogPageNumber >= result.totalPages) {
                        setCatalogPageNumber(result.totalPages - 1);
                    }
                }
            }).catch(requestError => {
                if (generation === catalogGeneration.current) setError(getErrorMessage(requestError));
            }).finally(() => {
                if (generation === catalogGeneration.current) setCatalogLoading(false);
            });
        }, search ? 250 : 0);
        return () => window.clearTimeout(timer);
    }, [selectedStoreId, catalogPageNumber, search, stockFilter, categoryFilter, catalogReload]);

    async function loadMoreCategories() {
        if (selectedStoreId === null || !categoryHasMore) return;
        const next = await productApi.getCategories(selectedStoreId, categoryPage + 1, 100);
        setCategoryOptions(current => [...current, ...next.items]);
        setCategoryPage(next.page);
        setCategoryHasMore(next.hasMore);
    }

    useEffect(() => {
        if (selectedStoreId === null) {
            return;
        }

        sessionStorage.setItem(
            "splynt.storeId",
            String(selectedStoreId)
        );

        /*
         * Loading data when the selected store changes is an
         * intentional synchronization with the backend API.
         */
        // oxlint-disable-next-line react/set-state-in-effect
        void loadInventory();
    }, [selectedStoreId, loadInventory]);

    function logout() {
        clearAccessToken();
        sessionStorage.removeItem("splynt.storeId");
        onLogout();
    }

    function openInventoryDialog(
        product: Product,
        operation: InventoryOperation
    ) {
        setInventorySelection({
            product,
            operation
        });
    }

    async function archiveProduct(product: Product) {
        if (selectedStoreId === null) {
            return;
        }

        const confirmed = window.confirm(
            `Archive "${product.name}"?\n\n`
            + "It will disappear from the active catalog, "
            + "but its inventory history will be preserved."
        );

        if (!confirmed) {
            return;
        }

        setArchivingProductId(product.id);
        setError("");

        try {
            await productApi.archive(
                selectedStoreId,
                product.id
            );

            await loadInventory();
        } catch (requestError) {
            setError(getErrorMessage(requestError));
        } finally {
            setArchivingProductId(null);
        }
    }

    async function restoreProduct(product: Product) {
        if (selectedStoreId === null) {
            return;
        }

        const confirmed = window.confirm(
            `Restore "${product.name}"?\n\n`
            + "The product will return to the active catalog "
            + "with its previous stock information."
        );

        if (!confirmed) {
            return;
        }

        setRestoringProductId(product.id);
        setError("");

        try {
            await productApi.restore(
                selectedStoreId,
                product.id
            );

            await loadInventory();
        } catch (requestError) {
            setError(getErrorMessage(requestError));
        } finally {
            setRestoringProductId(null);
        }
    }

    return (
        <div className="dashboard-layout">
            {deletionDialogOpen && <DeletionDialog account={account} onClose={() => setDeletionDialogOpen(false)} onChanged={onAccountChanged} onLogout={onLogout} />}
            {passwordDialogOpen && <PasswordDialog onClose={() => setPasswordDialogOpen(false)} onChanged={onLogout} />}
            <aside className="sidebar">
                <div>
                    <Brand light />

                    <div className="workspace-label">
                        Workspace
                    </div>

                    <div className="store-picker menu-field">
                        <span>Active store</span>
                        <MenuSelect ariaLabel="Active store" value={String(selectedStoreId ?? "")}
                            disabled={storeAccesses.length === 0}
                            options={storeAccesses.map(store => ({ value: String(store.id), label: store.name }))}
                            onChange={value => {
                                requestGeneration.current++;
                                setProducts([]); setArchivedProducts([]);
                                setInventorySelection(null); setProductDialogOpen(false); setDetailProduct(null);
                                setSearch(""); setCategoryFilter(""); setStockFilter("all");
                                setCatalogPageNumber(0); setCatalog(null);
                                setPosConnected(null);
                                activeStoreId.current = Number(value);
                                setSelectedStoreId(Number(value));
                            }}
                        />
                    </div>

                    <div className="store-management">
                        {(selectedStore?.role === "OWNER" || selectedStore?.role === "ADMIN") && <button className="navigation-item" onClick={() => setStoreDialog({ id: selectedStoreId })}>Store settings</button>}
                        {account.organizations.some(org => org.role === "OWNER" || org.role === "ADMIN") && <button className="navigation-item" onClick={() => setStoreDialog({ id: null })}>+ Add store</button>}
                    </div>
                    <nav className="sidebar-navigation" aria-label="Store pages">
                        <button className={`navigation-item ${view === "overview" ? "active" : ""}`}
                            type="button" onClick={() => openOverview()}><span aria-hidden="true">▦</span> Overview</button>
                        <button className="navigation-item" type="button" onClick={() => openOverview("low-stock-section")}>
                            <span aria-hidden="true">!</span> Low stock
                        </button>
                        <a className={`navigation-item ${view === "archive" ? "active" : ""}`}
                            aria-current={view === "archive" ? "page" : undefined} href="#/app/archived">
                            <span aria-hidden="true">↺</span> Archived
                            {archivedTotal > 0 && <span className="navigation-count">{archivedTotal.toLocaleString()}</span>}
                        </a>
                        {(selectedStore?.role === "OWNER" || selectedStore?.role === "ADMIN") &&
                            <a className={`navigation-item ${view === "invoices" ? "active" : ""}`}
                                aria-current={view === "invoices" ? "page" : undefined} href="#/app/invoices">Delivery invoices</a>}
                    </nav>
                </div>

                <div className="sidebar-account-area">
                    <div className="sidebar-account">
                        <button type="button" className="avatar account-toggle" aria-label="Account settings"
                            aria-expanded={accountMenuOpen} aria-controls="sidebar-account-actions"
                            onClick={() => setAccountMenuOpen(open => !open)}>
                            <span aria-hidden="true">{getInitials(account)}</span>
                        </button>
                        <div className="account-copy">
                            <strong>{account.fullName}</strong>
                            <span>{selectedStore?.role ?? "NO STORE"}</span>
                        </div>
                        <button className="logout-button" type="button" title="Sign out"
                            aria-label="Sign out" onClick={logout}>↗</button>
                    </div>
                    <div id="sidebar-account-actions" className="sidebar-account-actions" hidden={!accountMenuOpen}>
                        {!account.emailVerified && <a className="navigation-item" href="#/verify-email"
                            onClick={() => setAccountMenuOpen(false)}>Verify email</a>}
                        <button className="navigation-item" type="button" onClick={() => {
                            setAccountMenuOpen(false); setPasswordDialogOpen(true);
                        }}>Change password</button>
                        <button className="navigation-item" type="button" onClick={() => {
                            setAccountMenuOpen(false); setDeletionDialogOpen(true);
                        }}>Delete account or workspace</button>
                    </div>
                </div>
            </aside>

            <main className="dashboard-content">
                {view === "invoices" && ((selectedStore?.role === "OWNER" || selectedStore?.role === "ADMIN")
                    ? <DeliveryInvoices key={selectedStore.id} store={selectedStore.id} />
                    : <section className="content-card"><h2>Delivery invoices</h2><p>Select a store you manage to see its invoices.</p></section>)}
                {view === "overview" && <>
                <header className="dashboard-header">
                    <div>
                        <span className="eyebrow dark">
                            Inventory overview
                        </span>

                        <h1>
                            {selectedStore?.name
                                ?? "No active store"}
                        </h1>

                        <p>
                            {selectedStore
                                ? `${selectedStore.organizationName} · `
                                    + `${selectedStore.role}`
                                : "Create a store to begin."}
                        </p>
                    </div>
                    <div className="workspace-journey" aria-label="Your store setup progress">
                        <span className="journey-kicker">Your path to clarity</span>
                        <div className="journey-steps"><span className={posConnected ? "is-complete" : "is-current"}>Connect</span><span className={posConnected ? "is-current" : ""}>Review</span><span>Restock</span></div>
                    </div>
                </header>
                <section className={`connection-panel ${posConnected ? "is-connected" : ""}`} aria-label="Store integration">
                    <div className="connection-panel-label"><span className="connection-icon">⇄</span><div><strong>{posConnected === true ? "Store connected" : posConnected === false ? "Connect your store" : "Checking connection"}</strong><p>{posConnected === true ? "Your inventory link is ready." : posConnected === false ? "Start syncing your inventory when you're ready." : "Getting the latest connection status."}</p></div></div>
                    <CloverAutoSync
                        key={selectedStoreId}
                        canManage={selectedStore?.role === "OWNER" || selectedStore?.role === "ADMIN"}
                        storeId={selectedStoreId}
                        onConnectionChange={setPosConnected}
                        onSynchronized={() => loadInventory(true)}
                    />

                </section>

                {connectionResult && (
                    <div className={connectionResult === "connected" ? "message" : "message error-message"} role="status">
                        {connectionResult === "connected"
                            ? "POS is connected. Your inventory will appear after the first sync; use Sync from POS under Low-stock recommendations to check now."
                            : "POS wasn't connected. Try again from this browser and approve store access. If it keeps failing, contact support."}
                        <button type="button" className="button secondary compact" onClick={() => setConnectionResult(null)}>Dismiss</button>
                    </div>
                )}
                {error && (
                    <div className="message error-message">
                        {error}
                    </div>
                )}

                {unknownStock > 0 && <p className="message error-message" role="status">Stock is unknown for {unknownStock} products. They are excluded from low-stock alerts and inventory value. Check stock tracking in your POS system and sync again.</p>}
                {!loading && totalProducts === 0 && <aside className="setup-guide" aria-label="Getting started">
                    <strong>Your first inventory check</strong><span>01 · Set your store details</span><span>02 · Connect your POS system</span><span>03 · Review stock and set targets</span>
                    <p>Connect a supported provider above or add a product to explore. After importing, check quantities against your POS and set a minimum and target for each item.</p>
                </aside>}
                {posConnected === true && hasImportedProducts && <div className="inventory-pulse">
                    <span className="inventory-pulse-label">Inventory at a glance</span>
                    <div className="inventory-pulse-track" aria-hidden="true">
                        {aboveReorderLevel > 0 && <span className="inventory-pulse-stocked" style={{ flexGrow: aboveReorderLevel }} />}
                        {lowStockCount > 0 && <span className="inventory-pulse-low" style={{ flexGrow: lowStockCount }} />}
                        {unknownStock > 0 && <span className="inventory-pulse-unknown" style={{ flexGrow: unknownStock }} />}
                    </div>
                    <div className="inventory-pulse-key">
                        <span><i className="pulse-dot stocked" aria-hidden="true" />{aboveReorderLevel} above reorder level</span>
                        <span><i className="pulse-dot low" aria-hidden="true" />{lowStockCount} at or below reorder level</span>
                        {unknownStock > 0 && <span><i className="pulse-dot unknown" aria-hidden="true" />{unknownStock} unknown</span>}
                    </div>
                </div>}
                <section className="statistics-grid">
                    <StatCard
                        label="Total products"
                        value={totalProducts.toLocaleString()}
                        description="Active catalog items"
                    />

                    <StatCard
                        label="Low-stock products"
                        value={
                            lowStockCount.toLocaleString()
                        }
                        description="Require attention"
                        warning
                    />

                    <StatCard
                        label="Products in stock"
                        value={stockedProducts.toLocaleString()}
                        description={unknownStock ? `${unknownStock} products have unknown stock` : "Known positive balances"}
                    />

                    <StatCard
                        label="Inventory value"
                        value={formatCurrency(
                            inventoryValue,
                            selectedStore?.currencyCode
                        )}
                        description={catalogSummary?.partialInventoryValue ? "Partial value · missing costs, unknown or negative stock" : "Based on unit cost"}
                    />
                </section>

                <section
                    id="low-stock-section"
                    className="content-card"
                >
                    <div className="section-heading">
                        <div>
                            <span className="section-kicker">
                                Attention needed
                            </span>

                            <h2>
                                Low-stock recommendations
                            </h2>
                            <p>Suggestions refill each item to your target. They do not place orders.</p>
                        </div>

                        <div className="low-stock-heading-actions"><span className="badge warning-badge">
                            {lowStockCount}{" "}
                            {lowStockCount === 1
                                ? "item"
                                : "items"}
                        </span>
                        <button className="button secondary compact" type="button"
                            disabled={selectedStoreId === null || posConnected !== true || syncing || loading || (selectedStore?.role !== "OWNER" && selectedStore?.role !== "ADMIN")}
                            title="Pull the latest inventory from your POS and update these recommendations."
                            onClick={() => { if (selectedStoreId !== null) void (async () => {
                                setSyncing(true);
                                setError("");
                                try {
                                    await cloverApi.sync(selectedStoreId);
                                    await loadInventory(true);
                                } catch (failure) {
                                    setError(getErrorMessage(failure));
                                } finally {
                                    setSyncing(false);
                                }
                            })(); }}>
                            {syncing ? "Syncing…" : "Sync from POS"}
                        </button></div>
                    </div>

                    {loading ? (
                        <div className="empty-state">
                            Loading inventory…
                        </div>
                    ) : lowStockProducts.length === 0 ? (
                        <div className="empty-state">
                            <div className="empty-icon">
                                {totalProducts === 0 || unknownStock ? "?" : "✓"}
                            </div>

                            <h3>
                                {totalProducts === 0 ? "No inventory to review yet"
                                    : unknownStock ? "Some stock levels are unknown" : "Known stock levels look healthy"}
                            </h3>

                            <p>
                                {totalProducts === 0 ? "Recommendations appear after you import inventory or add products."
                                    : unknownStock ? "Resolve unknown stock before deciding whether every product is sufficiently stocked."
                                        : "No products with known stock currently meet their reorder thresholds."}
                            </p>
                        </div>
                    ) : (
                        <div className="low-stock-grid">
                            {lowStockProducts.map(product => (
                                <article
                                    className="low-stock-card"
                                    key={product.id}
                                >
                                    <h3><button type="button" className="product-name-button" onClick={() => setDetailProduct(product)}>{product.name} ↗</button></h3>

                                    <p>
                                        {product.category
                                            ?? "Uncategorized"}
                                        {" · "}
                                        {product.barcode}
                                    </p>

                                    <div className="stock-values">
                                        <div>
                                            <strong>
                                                {product.quantity ?? "Unknown"}
                                            </strong>

                                            <span>
                                                units remaining
                                            </span>
                                        </div>

                                        <div>
                                            <strong>
                                                {
                                                    product
                                                        .suggestedReorderQuantity
                                                }
                                            </strong>

                                            <span>
                                                suggested reorder
                                            </span>
                                        </div>
                                    </div>
                                </article>
                            ))}
                        </div>
                    )}
                    {attentionHasMore && <div className="catalog-pagination"><p className="catalog-count">Showing {products.length.toLocaleString()} of {attentionTotal.toLocaleString()} items needing attention.</p><button className="button secondary compact" type="button" onClick={() => void loadMoreAttention()}>Load more attention items</button></div>}
                </section>
                {selectedStore && (selectedStore.role === "OWNER" || selectedStore.role === "ADMIN") &&
                    <RestockRequests key={selectedStore.id} store={selectedStore.id} products={products} />}

                <section className="content-card">
                    <div className="section-heading">
                        <div>
                            <span className="section-kicker">
                                Store catalog
                            </span>

                            <h2>Products</h2>
                        </div>

                        <div className="catalog-heading-actions"><span className="badge">{(catalog?.summary.activeProducts ?? products.length).toLocaleString()} active</span>
                            <button className="button secondary compact" type="button" disabled={selectedStoreId === null}
                                onClick={() => setProductDialogOpen(true)}>+ Add product</button>
                        </div>
                    </div>

                    <div className="catalog-toolbar">
                        <label className="catalog-search"><span>Search products</span><input type="search" value={search} onChange={event => { setSearch(event.target.value); setCatalogPageNumber(0); }} placeholder="Search name, barcode, or brand…" /></label>
                        <div className="menu-field"><span>Stock status</span><MenuSelect ariaLabel="Stock status" value={stockFilter} onChange={value => { setStockFilter(value); setCatalogPageNumber(0); }} options={[{ value: "all", label: "All stock levels" }, { value: "low", label: "Low stock" }, { value: "out", label: "Out of stock" }, { value: "unknown", label: "Unknown stock" }]} /></div>
                        <div className="menu-field"><span>Category</span><MenuSelect ariaLabel="Category" value={categoryFilter} onChange={value => { setCategoryFilter(value); setCatalogPageNumber(0); }} options={[{ value: "", label: "All categories" }, ...categories.map(category => ({ value: category, label: category }))]} />
                            {catalog?.totalCategories != null && catalog.totalCategories > 0 && <small>{categories.length.toLocaleString()} of {catalog.totalCategories.toLocaleString()} categories</small>}
                            {categoryHasMore && <button className="button secondary compact" type="button" onClick={() => void loadMoreCategories()}>Load more categories</button>}</div>
                    </div>
                    {catalog && <p className="catalog-count" aria-live="polite">Showing {catalog.totalItems === 0 ? 0 : catalogPageNumber * catalog.size + 1}–{Math.min((catalogPageNumber + 1) * catalog.size, catalog.totalItems)} of {catalog.totalItems.toLocaleString()} matching products</p>}
                    {!catalogLoading && catalog && catalog.summary.activeProducts > 0 && catalog.totalItems === 0 && <div className="empty-state"><h3>No matching products</h3><p>Try another name, barcode, or stock filter.</p><button className="button secondary" onClick={() => { setSearch(""); setStockFilter("all"); setCategoryFilter(""); setCatalogPageNumber(0); }}>Clear filters</button></div>}
                    {catalogLoading ? (
                        <div className="empty-state">
                            Loading products…
                        </div>
                    ) : totalProducts === 0 ? (
                        <div className="empty-state">
                            <div className="empty-icon">
                                □
                            </div>

                            <h3>Your shelves start here.</h3>

                            <p>
                                Connect your POS system above to import inventory,
                                or add your first product manually.
                            </p>
                        </div>
                    ) : visibleProducts.length > 0 ? (
                        <div className="table-wrapper">
                            <table>
                                <thead>
                                    <tr>
                                        <th>Product</th>
                                        <th>Category</th>
                                        <th>Stock</th>
                                        <th>Reorder at</th>
                                        <th>Unit cost</th>
                                        <th>Status</th>
                                        <th>Actions</th>
                                    </tr>
                                </thead>

                                <tbody>
                                    {visibleProducts.map(product => (
                                        <tr key={product.id}>
                                            <td>
                                                <button type="button" className="product-name-button" onClick={() => setDetailProduct(product)}>{product.name} <span aria-hidden="true">↗</span></button>

                                                <span>
                                                    {product.brand
                                                        ?? "No brand"}
                                                    {" · "}
                                                    {product.barcode}
                                                </span>
                                            </td>

                                            <td>
                                                {product.category
                                                    ?? "Uncategorized"}
                                            </td>

                                            <td>
                                                {product.quantity ?? "Unknown"}
                                            </td>

                                            <td>
                                                {
                                                    product
                                                        .reorderLevel
                                                }
                                            </td>

                                            <td>
                                                {product.unitCost ===
                                                null
                                                    ? "—"
                                                    : formatCurrency(
                                                        product.unitCost,
                                                        selectedStore
                                                            ?.currencyCode
                                                    )}
                                            </td>

                                            <td>
                                                <span
                                                    className={
                                                        !product.stockKnown ? "stock-status unknown" : product.lowStock
                                                            ? "stock-status low"
                                                            : "stock-status healthy"
                                                    }
                                                >
                                                    {!product.stockKnown ? "Unknown stock" : product.lowStock
                                                        ? "Low stock"
                                                        : "Healthy"}
                                                </span>
                                            </td>

                                            <td>
                                                <div className="table-actions">
                                                    <button
                                                        className="button secondary compact"
                                                        type="button"
                                                        disabled={
                                                            product.source === "CLOVER" || (product.quantity ?? 0) <= 0
                                                        }
                                                        title={product.source === "CLOVER" ? "Manage stock in your POS system, then sync Splynt" : undefined}
                                                        onClick={() =>
                                                            openInventoryDialog(
                                                                product,
                                                                "sale"
                                                            )
                                                        }
                                                    >
                                                        Sale
                                                    </button>

                                                    <button
                                                        className="button secondary compact"
                                                        type="button"
                                                        disabled={product.source === "CLOVER"}
                                                        title={product.source === "CLOVER" ? "Manage stock in your POS system, then sync Splynt" : undefined}
                                                        onClick={() =>
                                                            openInventoryDialog(
                                                                product,
                                                                "restock"
                                                            )
                                                        }
                                                    >
                                                        Restock
                                                    </button>

                                                    <button
                                                        className="button danger compact"
                                                        type="button"
                                                        disabled={
                                                            archivingProductId
                                                            === product.id
                                                        }
                                                        onClick={() =>
                                                            void archiveProduct(
                                                                product
                                                            )
                                                        }
                                                    >
                                                        {
                                                            archivingProductId
                                                            === product.id
                                                                ? "Archiving..."
                                                                : "Archive"
                                                        }
                                                    </button>
                                                </div>
                                            </td>
                                        </tr>
                                    ))}
                                </tbody>
                            </table>
                        </div>
                    ) : null}
                    {catalog && catalog.totalPages > 1 && <nav className="catalog-pagination" aria-label="Product pages">
                        <button className="button secondary compact" type="button" disabled={catalogPageNumber === 0 || catalogLoading}
                            onClick={() => setCatalogPageNumber(page => Math.max(0, page - 1))}>Previous</button>
                        <span>Page {catalogPageNumber + 1} of {catalog.totalPages.toLocaleString()}</span>
                        <button className="button secondary compact" type="button" disabled={catalogPageNumber + 1 >= catalog.totalPages || catalogLoading}
                            onClick={() => setCatalogPageNumber(page => page + 1)}>Next</button>
                    </nav>}
                </section>

                </>}
                {view === "archive" && <section
                    id="archived-products-section"
                    className="content-card"
                >
                    <div className="section-heading">
                        <div>
                            <span className="section-kicker">
                                Product history
                            </span>

                            <h2>Archived products</h2>

                            <p>
                                Restore products without losing
                                their inventory history.
                            </p>
                        </div>

                        <span className="badge">
                            {archivedTotal.toLocaleString()} archived
                        </span>
                    </div>

                    {loading ? (
                        <div className="empty-state">
                            Loading archived products…
                        </div>
                    ) : archivedProducts.length === 0 ? (
                        <div className="empty-state">
                            <div className="empty-icon">
                                {unknownStock ? "?" : "✓"}
                            </div>

                            <h3>No archived products</h3>

                            <p>
                                Archived products will appear here
                                and can be restored later.
                            </p>
                        </div>
                    ) : (
                        <div className="table-wrapper">
                            <table>
                                <thead>
                                    <tr>
                                        <th>Product</th>
                                        <th>Category</th>
                                        <th>Last stock</th>
                                        <th>Barcode</th>
                                        <th>Status</th>
                                        <th>Action</th>
                                    </tr>
                                </thead>

                                <tbody>
                                    {archivedProducts.map(product => (
                                        <tr key={product.id}>
                                            <td>
                                                <button type="button" className="product-name-button" onClick={() => setDetailProduct(product)}>{product.name} <span aria-hidden="true">↗</span></button>

                                                <span>
                                                    {product.brand
                                                        ?? "No brand"}
                                                </span>
                                            </td>

                                            <td>
                                                {product.category
                                                    ?? "Uncategorized"}
                                            </td>

                                            <td>
                                                {product.quantity ?? "Unknown"}
                                            </td>

                                            <td>
                                                {product.barcode}
                                            </td>

                                            <td>
                                                <span className="stock-status archived">
                                                    Archived
                                                </span>
                                            </td>

                                            <td>
                                                <button
                                                    className="button secondary compact"
                                                    type="button"
                                                    disabled={
                                                        restoringProductId
                                                        === product.id
                                                    }
                                                    onClick={() =>
                                                        void restoreProduct(
                                                            product
                                                        )
                                                    }
                                                >
                                                    {
                                                        restoringProductId
                                                        === product.id
                                                            ? "Restoring..."
                                                            : "Restore"
                                                    }
                                                </button>
                                            </td>
                                        </tr>
                                    ))}
                                </tbody>
                            </table>
                        </div>
                    )}
                    {archivedHasMore && <div className="catalog-pagination"><p className="catalog-count">Showing {archivedProducts.length.toLocaleString()} of {archivedTotal.toLocaleString()} archived products.</p><button className="button secondary compact" type="button" onClick={() => void loadMoreArchived()}>Load more archived products</button></div>}
                </section>}
            </main>

            {storeDialog && <StoreSettingsDialog storeId={storeDialog.id} organizations={account.organizations}
                onClose={() => setStoreDialog(null)} onSaved={async id => {
                    const refreshed = await accountApi.getCurrent();
                    onAccountChanged(refreshed);
                    requestGeneration.current++;
                    if (id !== selectedStoreId) { setProducts([]); setArchivedProducts([]); }
                    setInventorySelection(null); setProductDialogOpen(false); setDetailProduct(null);
                    activeStoreId.current = id; setSelectedStoreId(id);
                }} />}
            {detailProduct && selectedStoreId !== null && <ProductDetailsDialog
                key={`${selectedStoreId}-${detailProduct.id}`}
                product={detailProduct} storeId={selectedStoreId}
                timezone={selectedStore?.timezone ?? "UTC"}
                canManage={selectedStore?.role === "OWNER" || selectedStore?.role === "ADMIN"}
                onClose={() => setDetailProduct(null)} onSaved={loadInventory} />}
            {productDialogOpen
                && selectedStoreId !== null && (
                <ProductDialog
                    storeId={selectedStoreId}
                    onClose={() =>
                        setProductDialogOpen(false)
                    }
                    onSaved={async () => {
                        await loadInventory();
                    }}
                />
            )}

            {inventorySelection
                && selectedStoreId !== null && (
                <InventoryDialog
                    storeId={selectedStoreId}
                    product={inventorySelection.product}
                    operation={
                        inventorySelection.operation
                    }
                    onClose={() =>
                        setInventorySelection(null)
                    }
                    onSaved={async () => {
                        await loadInventory(true);
                    }}
                />
            )}
        </div>
    );
}

interface StatCardProps {
    label: string;
    value: string;
    description: string;
    warning?: boolean;
}

function StatCard({
    label,
    value,
    description,
    warning = false
}: StatCardProps) {
    return (
        <article
            className={
                warning
                    ? "statistic-card warning-card"
                    : "statistic-card"
            }
        >
            <span>{label}</span>
            <strong>{value}</strong>
            <small>{description}</small>
        </article>
    );
}

function scrollToSection(sectionId: string) {
    document
        .getElementById(sectionId)
        ?.scrollIntoView({
            behavior: "smooth"
        });
}

function getInitials(account: Account): string {
    return (
        `${account.firstName.charAt(0)}`
        + `${account.lastName.charAt(0)}`
    ).toUpperCase();
}

function formatCurrency(
    value: number,
    currencyCode = "USD"
): string {
    return new Intl.NumberFormat("en-US", {
        style: "currency",
        currency: currencyCode
    }).format(value);
}

function getErrorMessage(error: unknown): string {
    if (error instanceof Error) {
        return error.message;
    }

    return "Unable to load inventory.";
}
