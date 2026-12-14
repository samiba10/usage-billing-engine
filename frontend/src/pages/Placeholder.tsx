import { useParams } from 'react-router';

/** Stand-in for the screens Tasks 13-16 build. */
export function Placeholder({ title, param }: { title: string; param?: string }) {
  const params = useParams();
  const heading = param ? `${title} ${params[param] ?? ''}` : title;
  return (
    <div>
      <h1 className="text-xl font-semibold">{heading}</h1>
      <p className="mt-2 text-sm text-slate-500">This screen is coming in a later step.</p>
    </div>
  );
}
