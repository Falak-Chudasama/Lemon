import type { ReactNode } from 'react'

interface PageShellProps {
  title: string
  description?: string
  icon?: ReactNode
  actions?: ReactNode
  children: ReactNode
}

export function PageShell({ title, description, icon, actions, children }: PageShellProps) {
  return (
    <main className="mx-auto w-full max-w-4xl px-4 sm:px-6 pt-6 sm:pt-8 pb-24 sm:pb-20 animate-page-enter">
      <header className="mb-7 sm:mb-9 flex items-start justify-between gap-4">
        <div>
          <div className="flex items-center gap-3.5">
            {icon && (
              <div className="flex h-12 w-12 items-center justify-center rounded-2xl bg-stone-100 dark:bg-stone-800 text-stone-800 dark:text-stone-200 border border-black/[0.04] dark:border-white/[0.08] shadow-2xs [&>svg]:h-6 [&>svg]:w-6">
                {icon}
              </div>
            )}
            <h1 className="text-3xl sm:text-4xl font-extrabold tracking-tight text-stone-900 dark:text-stone-50 font-sans">
              {title}
            </h1>
          </div>
          {description && (
            <p className="mt-2.5 max-w-2xl text-base sm:text-lg text-stone-600 dark:text-stone-400 leading-relaxed font-sans">
              {description}
            </p>
          )}
        </div>
        {actions && <div className="shrink-0 pt-1.5">{actions}</div>}
      </header>

      <section className="space-y-7 sm:space-y-8">
        {children}
      </section>
    </main>
  )
}
