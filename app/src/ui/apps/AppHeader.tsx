import type { ReactNode } from 'react';
import { ChevronLeft } from 'lucide-react';
import { APPS, AppGlyph } from '../lib/meta';
import type { AppKey } from '../state';

export function AppHeader({ app, title, sub, onBack, right, avatar }: {
  app: AppKey; title?: string; sub?: ReactNode; onBack?: () => void; right?: ReactNode; avatar?: ReactNode;
}) {
  return (
    <header className="app-head" style={{ ['--tint' as string]: APPS[app].tint }}>
      {onBack ? (
        <button className="app-back" onClick={onBack} aria-label="Back" data-ghost={`${app}.back`}><ChevronLeft size={22} /></button>
      ) : (
        <span className="app-head-icon"><AppGlyph app={app} size={16} /></span>
      )}
      {avatar}
      <div className="app-head-text">
        <div className="app-head-title">{title ?? APPS[app].label}</div>
        {sub && <div className="app-head-sub">{sub}</div>}
      </div>
      {right && <div className="app-head-right">{right}</div>}
    </header>
  );
}

const AV = ['#0B7A5E', '#C8561B', '#3653C4', '#9E2A45', '#6B4FA0', '#1F7A3F', '#8A6A00'];
export function Avatar({ name, size = 38 }: { name: string; size?: number }) {
  const h = [...name].reduce((a, c) => a + c.charCodeAt(0), 0);
  const initials = name.split(/\s+/).filter(Boolean).slice(0, 2).map((p) => p[0]?.toUpperCase()).join('') || '?';
  return (
    <span className="avatar" style={{ width: size, height: size, background: AV[h % AV.length], fontSize: size * 0.38 }} aria-hidden="true">
      {initials}
    </span>
  );
}
