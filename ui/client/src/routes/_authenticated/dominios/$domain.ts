import { createFileRoute } from "@tanstack/react-router";

import { useLastDomainStore } from "@app/stores/useLastDomainStore";

// Every domain page remembers its domain for the sidebar (ADR 0002).
export const Route = createFileRoute("/_authenticated/dominios/$domain")({
  beforeLoad: ({ params }) => {
    useLastDomainStore.getState().setLastDomain(params.domain);
  },
});
