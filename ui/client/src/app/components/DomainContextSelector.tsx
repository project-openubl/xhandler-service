import type React from "react";

import { useNavigate } from "@tanstack/react-router";

import { Divider, PageSection } from "@patternfly/react-core";

import { useDomainsEnabled } from "@app/hooks/useDomainsEnabled";
import { useSelectedDomain } from "@app/hooks/useSelectedDomain";
import {
  isDomainDeleting,
  useMyDomainsQuery,
} from "@app/queries/xhandler/domains";

import { TypeaheadSelect } from "./TypeaheadSelect";

/**
 * Page-level selector of the domain in the URL (`$domain`, ADR 0002): switching keeps the page
 * and re-scopes every query. `GET /domains` has no search, so it filters the user's domains
 * client-side. Shown even with a single domain, so the page says which domain it is; hidden
 * when domains are disabled.
 */
export const DomainContextSelector: React.FC = () => {
  const domainsEnabled = useDomainsEnabled();
  const domain = useSelectedDomain();
  const navigate = useNavigate();
  const { data: domains = [] } = useMyDomainsQuery();

  // Hidden with domains disabled, as pulp-ui-2's: everything is the default domain
  if (!domainsEnabled) {
    return null;
  }

  const options = domains
    // A deleting domain's pages are gone
    .filter((item) => !!item.name && !isDomainDeleting(item))
    .map((item) => ({
      value: item.name ?? "",
      label: item.name ?? "",
      description: item.description || undefined,
    }));

  return (
    <>
      <PageSection>
        <TypeaheadSelect
          id="domain-context-selector"
          ariaLabel="Seleccionar dominio"
          placeholder="Seleccionar dominio"
          options={options}
          value={domain}
          onChange={(value) => {
            if (value && value !== domain) {
              void navigate({
                to: ".",
                params: (prev) => ({ ...prev, domain: value }),
              });
            }
          }}
          // The value is the name itself, so it shows even if the list misses it.
          selectedLabel={domain}
          isToggleFullWidth={false}
        />
      </PageSection>
      <Divider />
    </>
  );
};
