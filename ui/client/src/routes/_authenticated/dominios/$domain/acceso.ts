import { createFileRoute } from "@tanstack/react-router";

import { DomainAccess } from "@app/pages/xhandler/domains/domain-access/DomainAccess";

export const Route = createFileRoute("/_authenticated/dominios/$domain/acceso")(
  {
    component: DomainAccess,
  },
);
