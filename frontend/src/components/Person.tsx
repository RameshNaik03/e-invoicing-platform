import type { ReactNode } from 'react';
import { initial } from '../format';

/** A circle with a letter, a headline and a line below. Dashed while the decision is open. */
export function Person({ name, open = false, title, children }: {
  /** null while nobody in particular is meant. */
  name: string | null;
  open?: boolean;
  title: ReactNode;
  children: ReactNode;
}) {
  return (
    <div className="person">
      <span className={open ? 'avatar avatar-open' : 'avatar'} aria-hidden="true">
        {name ? initial(name) : '?'}
      </span>
      <div>
        <div className="person-title">{title}</div>
        <div className="person-text">{children}</div>
      </div>
    </div>
  );
}
