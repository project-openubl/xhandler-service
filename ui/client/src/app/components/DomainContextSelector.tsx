import type React from "react";
import { useState } from "react";

import { useNavigate } from "@tanstack/react-router";

import { Divider, PageSection } from "@patternfly/react-core";

import { DROPDOWN_PAGE_SIZE } from "@app/constants";
import { useDebouncedValue } from "@app/hooks/useDebouncedValue";
import { useDomainsEnabled } from "@app/hooks/useDomainsEnabled";
import { useSelectedDomain } from "@app/hooks/useSelectedDomain";
import {
  isDomainDeleting,
  useDomainsListQuery,
} from "@app/queries/xhandler/domains";

import { TypeaheadSelect } from "./TypeaheadSelect";

/**
 * Page-level selector of the domain in the URL (`$domain`, ADR 0002): switching keeps the page
 * and re-scopes every query. As pulp-ui-2's, it searches the user's domains server-side, only
 * while open. Shown even with a single domain, so the page says which domain it is; hidden when
 * domains are disabled.
 */
export const DomainContextSelector: React.FC = () => {
  const domainsEnabled = useDomainsEnabled();
  const domain = useSelectedDomain();
  const navigate = useNavigate();

  const [isOpen, setIsOpen] = useState(false);
  const [term, setTerm] = useState("");
  const debouncedTerm = useDebouncedValue({ value: term });

  const { data, isFetching } = useDomainsListQuery({
    params: {
      limit: DROPDOWN_PAGE_SIZE,
      offset: 0,
      ordering: "name",
      name__icontains: debouncedTerm || undefined,
    },
    options: { enabled: domainsEnabled && isOpen },
  });

  // Hidden with domains disabled, as pulp-ui-2's: everything is the default domain
  if (!domainsEnabled) {
    return null;
  }

  const options = (data?.results ?? [])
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
          onFilterChange={setTerm}
          onOpenChange={setIsOpen}
          isLoading={isFetching}
          // The value is the name itself, so it shows even outside the search page.
          selectedLabel={domain}
          isToggleFullWidth={false}
        />
      </PageSection>
      <Divider />
    </>
  );
};
