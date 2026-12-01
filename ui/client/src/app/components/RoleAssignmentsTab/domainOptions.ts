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

/** A domain's href in the API, as pulp's role assignments name it (`domain`, `content_object`). */
export const domainHref = (name: string) =>
  `/xhandler/${DEFAULT_DOMAIN}/api/v1/domains/${name}/`;

/** The last segment of an href: a domain's name in its href. */
export const hrefName = (href: string) =>
  href.split("/").filter(Boolean).at(-1) ?? href;
