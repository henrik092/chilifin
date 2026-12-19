import { ArrowRight } from 'lucide-react'
import type { Context } from './contracts'
import { languages } from './language'

type Props = { t: Context['t']; language: string; select: (tag: string) => void }

export function LanguagePicker({ language, select, t }: Props) {
  return (
    <select value={language} aria-label={t('Language', 'Sprache')} onChange={(e) => select(e.target.value)}>
      {languages.map(({ tag, name }) => (
        <option key={tag} value={tag} lang={tag} dir="auto">
          {name}
        </option>
      ))}
    </select>
  )
}

export function ChooseLanguage({ next, ...props }: Props & { next: () => void }) {
  const { t } = props
  return (
    <main className="entrance">
      <section className="login">
        <header>
          <img src="/icon.svg" alt="" width="50" />
          ChiliFin
        </header>
        <h1>{t('Choose your language', 'Sprache auswählen')}</h1>
        <form
          onSubmit={(e) => {
            e.preventDefault()
            next()
          }}
        >
          <LanguagePicker {...props} />
          <button className="primary">
            {t('Continue', 'Weiter')}
            <ArrowRight />
          </button>
        </form>
      </section>
    </main>
  )
}
