import { createFileRoute } from "@tanstack/react-router";

import { DomainList } from "@app/pages/xhandler/domains/domain-list/DomainList";

export const Route = createFileRoute("/_authenticated/dominios/")({
  component: DomainList,
});
