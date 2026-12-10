import {createRoot} from 'react-dom/client';
import {WorkerApp} from './WorkerApp';
import {AdminApp} from './AdminApp';
import './admin.css';
const root = createRoot(document.getElementById("root")!);
const render = () => root.render(location.hash === "#/worker" ? <WorkerApp /> : <AdminApp />);
window.addEventListener("hashchange", render);
render();
