import { createFileRoute } from "@tanstack/react-router";

import { DomainSettings } from "@app/pages/xhandler/domains/domain-settings/DomainSettings";

export const Route = createFileRoute(
  "/_authenticated/dominios/$domain/configuracion",
)({
  component: DomainSettings,
});
