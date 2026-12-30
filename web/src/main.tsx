import "@fontsource-variable/newsreader/opsz.css";
import "@fontsource-variable/newsreader/opsz-italic.css";
import "@fontsource-variable/public-sans";
import "./style.css";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { createBrowserRouter, RouterProvider } from "react-router";
import { Problem } from "./api";
import { DatasetPage } from "./pages/dataset";
import { Desk } from "./pages/desk";
import { Landing } from "./pages/landing";
import { NewDataset } from "./pages/new-dataset";
import { Missing } from "./pages/missing";
import { PublicPage } from "./pages/public";
import { Settings } from "./pages/settings";
import { SignIn } from "./pages/sign-in";
import { Shell } from "./shell";

const client = new QueryClient({ defaultOptions: { queries: { staleTime: 10_000, retry: (count, problem) => count < 2 && !(problem instanceof Problem && problem.status < 500) } } });

const router = createBrowserRouter([
  { path: "/", Component: Landing },
  { path: "/login", element: <SignIn key="in" isNew={false} /> },
  { path: "/register", element: <SignIn key="up" isNew /> },
  { path: "/p/:code", Component: PublicPage },
  { Component: Shell, children: [
    { path: "/desk", Component: Desk },
    { path: "/desk/new", Component: NewDataset },
    { path: "/desk/:id", Component: DatasetPage },
    { path: "/desk/:id/:part", Component: DatasetPage },
    { path: "/settings", Component: Settings },
  ] },
  { path: "*", Component: Missing },
]);

createRoot(document.getElementById("root")!).render(<StrictMode><QueryClientProvider client={client}><RouterProvider router={router} /></QueryClientProvider></StrictMode>);
