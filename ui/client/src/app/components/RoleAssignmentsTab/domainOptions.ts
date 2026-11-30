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
