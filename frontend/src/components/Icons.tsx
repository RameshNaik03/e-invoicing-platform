/** Decoration only: the text next to an icon always says the same. */
export function CheckIcon() {
  return (
    <svg className="icon icon-pass" viewBox="0 0 20 20" aria-hidden="true">
      <path d="M3.5 10.5 8 15l8.5-9" />
    </svg>
  );
}

export function CrossIcon() {
  return (
    <svg className="icon icon-fail" viewBox="0 0 20 20" aria-hidden="true">
      <path d="m4 4 12 12M16 4 4 16" />
    </svg>
  );
}
