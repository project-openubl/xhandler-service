import { DEFAULT_DOMAIN } from "@app/constants";

interface IDomainOptionsOptions {
  /** The user's own domains' names. */
  names: string[];
  term: string;
}

/**
 * The domain picker's options: the user's own domains matching the term, plus the term itself,
 * since a platform admin assigns on domains they can't list.
 */
export const domainOptions = ({ names, term }: IDomainOptionsOptions) => {
  const query = term.trim();
  const matching = names
    .filter((name) => name.toLowerCase().includes(query.toLowerCase()))
    .map((name) => ({ value: name, label: name }));
  return query && !names.includes(query)
    ? [...matching, { value: query, label: `Usar «${query}»` }]
    : matching;
};

/** An href no domain has: filters by a domain that doesn't exist find nothing. */
export const NO_DOMAIN_HREF = `/xhandler/${DEFAULT_DOMAIN}/api/v1/domains/00000000-0000-0000-0000-000000000000/`;

/** The last segment of an href: a domain's pk in its href, shown while its name loads. */
export const hrefName = (href: string) =>
  href.split("/").filter(Boolean).at(-1) ?? href;
