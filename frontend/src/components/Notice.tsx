/** The result of an action the user just took (a job run, a re-rate), announced to screen readers. */
export function Notice({ children }: { children: string }) {
  return (
    <p role="status" className="rounded-md border border-sky-200 bg-sky-50 px-4 py-2 text-sm text-sky-800">
      {children}
    </p>
  );
}
