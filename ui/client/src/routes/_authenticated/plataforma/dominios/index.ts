import { createFileRoute } from "@tanstack/react-router";

import { PlatformDomainList } from "@app/pages/platform/domains/domain-list/PlatformDomainList";
import { PLATFORM_DOMAIN_LIST_STATE } from "@app/pages/platform/domains/domain-list/platformDomainListState";
import { listSearch } from "@app/utils/listState";

const { validateSearch, search } = listSearch(PLATFORM_DOMAIN_LIST_STATE);

export const Route = createFileRoute("/_authenticated/plataforma/dominios/")({
  validateSearch,
  search,
  component: PlatformDomainList,
});
