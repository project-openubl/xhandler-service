/** What changed between two label sets: labels to set and keys to unset. */
export const labelChanges = ({
  before,
  after,
}: {
  before: Record<string, string>;
  after: Record<string, string>;
}) => ({
  set: Object.fromEntries(
    Object.entries(after).filter(([key, value]) => before[key] !== value),
  ),
  unset: Object.keys(before).filter((key) => !(key in after)),
});
