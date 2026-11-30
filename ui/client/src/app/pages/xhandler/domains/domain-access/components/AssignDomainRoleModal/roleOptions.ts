import type { ITypeaheadOption } from "@app/components/TypeaheadSelect";

/** xhandler's locked domain roles, offered first: domain admins can't list roles (`view_role`). */
export const LOCKED_DOMAIN_ROLES = [
  "xhandler.domain_owner",
  "xhandler.domain_admin",
  "xhandler.domain_operator",
  "xhandler.domain_viewer",
] as const;

interface IRoleOptionsOptions {
  /** Roles known besides the locked ones: held on the domain, or listed (with `view_role`). */
  known: { name: string; description?: string }[];
  term: string;
}

/**
 * The role picker's options: the locked domain roles first, then the other known roles, then
 * the typed name itself (a custom role the user can't list), each once, matching the term.
 */
export const roleOptions = ({
  known,
  term,
}: IRoleOptionsOptions): ITypeaheadOption[] => {
  const query = term.trim();
  const byName = new Map<string, string | undefined>();
  LOCKED_DOMAIN_ROLES.forEach((name) => byName.set(name, undefined));
  known.forEach(({ name, description }) =>
    byName.set(name, description ?? byName.get(name)),
  );
  const options = [...byName.entries()]
    .filter(([name]) => name.toLowerCase().includes(query.toLowerCase()))
    .map(([name, description]) => ({ value: name, label: name, description }));
  return query && !byName.has(query)
    ? [...options, { value: query, label: `Usar «${query}»` }]
    : options;
};
