import React from 'react';
import { FolderOpen, Home, Library, Search } from 'lucide-react';
import type { AccentColor, NavTab } from '../types/music';
import { getAccentTokens } from '../utils/themeTokens';

interface FloatingBottomNavProps {
  activeTab: NavTab;
  onSelectTab: (tab: NavTab) => void;
  accentColor: AccentColor;
}

const NAV_ITEMS: { id: NavTab; label: string; icon: React.ComponentType<{ className?: string }> }[] = [
  { id: 'home', label: 'Home', icon: Home },
  { id: 'library', label: 'Library', icon: Library },
  { id: 'local', label: 'Local Music', icon: FolderOpen },
  { id: 'search', label: 'Search', icon: Search },
];

export const FloatingBottomNav: React.FC<FloatingBottomNavProps> = ({
  activeTab,
  onSelectTab,
  accentColor,
}) => {
  const accent = getAccentTokens(accentColor);

  return (
    <nav
      aria-label="Primary Navigation"
      className="fixed bottom-2 left-1/2 -translate-x-1/2 z-40 w-[calc(100%-1.25rem)] max-w-md md:max-w-lg pb-[env(safe-area-inset-bottom)]"
    >
      <div
        className="grid grid-cols-4 items-center gap-1 p-1 rounded-full border border-white/12 bg-zinc-950/85 backdrop-blur-2xl shadow-[0_14px_40px_rgba(0,0,0,0.7)]"
      >
        {NAV_ITEMS.map((item) => {
          const Icon = item.icon;
          const isActive = activeTab === item.id;
          return (
            <button
              key={item.id}
              type="button"
              onClick={() => onSelectTab(item.id)}
              aria-current={isActive ? 'page' : undefined}
              className={`min-h-[44px] flex flex-col sm:flex-row items-center justify-center gap-0.5 sm:gap-2 px-2 py-1 rounded-full text-[10px] sm:text-xs font-medium transition-colors duration-100 whitespace-nowrap focus-visible:outline-none focus-visible:ring-2 ${accent.ring} ${
                isActive
                  ? 'bg-white/14 text-white shadow-inner'
                  : 'text-zinc-400 hover:text-zinc-200 hover:bg-white/[0.05]'
              }`}
            >
              <Icon className={`w-4 h-4 shrink-0 ${isActive ? accent.text : ''}`} />
              <span className="truncate">{item.label}</span>
            </button>
          );
        })}
      </div>
    </nav>
  );
};
