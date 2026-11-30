import { createFileRoute } from "@tanstack/react-router";

import { DomainList } from "@app/pages/xhandler/domains/domain-list/DomainList";
import { DOMAIN_LIST_STATE } from "@app/pages/xhandler/domains/domain-list/domainListState";
import { listSearch } from "@app/utils/listState";

const { validateSearch, search } = listSearch(DOMAIN_LIST_STATE);

export const Route = createFileRoute("/_authenticated/dominios/")({
  validateSearch,
  search,
  component: DomainList,
});
