import type React from "react";

import { useNavigate } from "@tanstack/react-router";

import { Divider, PageSection } from "@patternfly/react-core";

import { DOMAIN_ROLE_LABELS, type DomainRole } from "@app/hooks/useDomainRole";
import { useSelectedDomain } from "@app/hooks/useSelectedDomain";
import { useMyDomainsQuery } from "@app/queries/xhandler/domains";

import { TypeaheadSelect } from "./TypeaheadSelect";

/**
 * Page-level selector of the domain in the URL (`$domain`, ADR 0002): switching keeps the page
 * and re-scopes every query. `GET /domains` has no search, so it filters the user's domains
 * client-side; hidden with a single membership (nothing to switch to).
 */
export const DomainContextSelector: React.FC = () => {
  const domain = useSelectedDomain();
  const navigate = useNavigate();
  const { data: domains = [] } = useMyDomainsQuery();

  if (domains.length < 2) {
    return null;
  }

  const options = domains
    .filter((item) => !!item.name)
    .map((item) => ({
      value: item.name ?? "",
      label: item.name ?? "",
      description: [
        item.description,
        DOMAIN_ROLE_LABELS[item.role as DomainRole] ?? item.role,
      ]
        .filter(Boolean)
        .join(" · "),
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
