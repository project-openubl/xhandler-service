import { createFileRoute, redirect } from "@tanstack/react-router";

// Administración opens on its users (ADR 0017).
export const Route = createFileRoute("/_authenticated/administracion/")({
  beforeLoad: () => {
    throw redirect({ to: "/administracion/usuarios", replace: true });
  },
});
