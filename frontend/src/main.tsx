import { StrictMode } from "react"
import { createRoot } from "react-dom/client"
import { BrowserRouter, Navigate, Route, Routes } from "react-router"
import { QueryClient, QueryClientProvider } from "@tanstack/react-query"
import { Refactorings } from "./features/Refactorings"
import { Workspace } from "./features/Workspace"
import "./styles.css"

const client = new QueryClient({ defaultOptions: { queries: { retry: 1 } } })
const root = document.getElementById("root")
if (!root) throw new Error("The application root is missing.")

createRoot(root).render(
  <StrictMode>
    <QueryClientProvider client={client}>
      <BrowserRouter>
        <Routes>
          <Route path="/" element={<Refactorings />} />
          <Route path="/refactorings/:id" element={<Workspace />} />
          <Route path="*" element={<Navigate to="/" replace />} />
        </Routes>
      </BrowserRouter>
    </QueryClientProvider>
  </StrictMode>,
)
