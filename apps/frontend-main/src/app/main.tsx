import { createRoot } from "react-dom/client";
import { tryReloadOnChunkError } from "@/shared/lib";
import "./styles/index.css";
import App from "./App";

window.addEventListener("vite:preloadError", (event) => {
  event.preventDefault();
  tryReloadOnChunkError();
});

createRoot(document.getElementById("root")!).render(<App />);
