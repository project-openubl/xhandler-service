import { createFileRoute, redirect } from "@tanstack/react-router";

// A domain's landing page is its companies (ADR 0002).
export const Route = createFileRoute("/_authenticated/dominios/$domain/")({
  beforeLoad: ({ params }) => {
    throw redirect({
      to: "/dominios/$domain/empresas",
      params,
      replace: true,
    });
  },
});
