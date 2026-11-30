/** A tab or section title with its count, `Roles (3)`; just the label while the count is unknown. */
export const withCount = (label: string, count?: number | null) =>
  count === undefined || count === null ? label : `${label} (${count})`;
