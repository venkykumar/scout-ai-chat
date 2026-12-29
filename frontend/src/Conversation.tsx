import { Compass, File, ArrowUp, ChevronDown, ListTree } from 'lucide-react'
import { useRef, useState, useEffect } from 'react'
import { Reply, Scenario, Turn, usd } from './api'

function Balance({ reply }: {reply: Reply}) {
  const account = reply.evidence.find(s => s.id === 'A1')
  if (!account || reply.status !== 'Verified') return null
  const total = Number(account.facts.Total)
  const available = Number(account.facts.Available)
  return <div className="balance">
    <div className="spread"><strong>Total balance</strong><b>{usd(total)}</b></div>
    <div className="bar"><div style={{width: (available / total * 100) + '%'}} /></div>
    <div className="legend">
      <span>Available <b>{usd(available)}</b></span>
      <span>{account.facts.Reason === 'PENDING_CHECK' ? 'On hold' : 'Reserved'} <b>{usd(total-available)}</b></span>
    </div>
  </div>
}

function Answer({ turn, inspect }: {turn: Turn; inspect: (id?: string) => void}) {
  const { reply } = turn
  const handoff = reply.handoff
  return <article>
    <div className="bubble">{turn.question}</div>
    <div className="bot"><span className="avatar"><Compass /></span> Scout</div>
    <div className="response">
      <p>{reply.answer.split(/(\$[\d,]+ now|\w+day, \w+ \d+)/).map((part, i) =>
        i % 2 ? <strong key={i}>{part}</strong> : part)}</p>
      <Balance reply={reply}/>
      {handoff && <section className="handoff">
        <strong>{handoff.team} · Draft only</strong>
        <p>{handoff.reason}. {handoff.nextAction}</p>
        {handoff.sources.length > 0 && <small>Evidence on file · {handoff.sources.join(', ')}</small>}
      </section>}
      {reply.evidence.length > 0 && <>
        <div className="muted">Sources</div>
        <div className="sources">{reply.evidence.map(s => <button key={s.id} onClick={() => inspect(s.id)}>
          <File />{s.name}
        </button>)}</div>
      </>}
      <button className="mobile-trace" onClick={() => inspect()}><ListTree/>Execution trace</button>
    </div>
  </article>
}

interface Props {
  examples: Scenario[]; selected: string; change: (id: string) => void;
  turns: Turn[]; send: (question: string) => void; busy: boolean; error: string;
  inspect: (index: number, id?: string) => void
}

export function Conversation({examples, selected, change, turns, send, busy, error, inspect}: Props) {
  const [draft, setDraft] = useState('')
  const log = useRef<HTMLDivElement>(null)
  const latest = turns.at(-1)?.reply
  useEffect(() => {
    if (log.current) log.current.scrollTop = turns.length <= 1 ? 0 : log.current.scrollHeight
  }, [turns, error])
  function submit(question: string) {
    if (busy || !question.trim()) return
    setDraft('')
    send(question.trim())
  }
  return <main>
    <div className="scenario">
      <label htmlFor="scenario">Scenario</label>
      <div className="select">
        <select id="scenario" value={selected} disabled={busy} onChange={e => change(e.target.value)}>
          {examples.map(s => <option key={s.id} value={s.id}>{s.label}</option>)}
        </select><ChevronDown/>
      </div>
    </div>
    <div className="log" ref={log} role="log" aria-label="Conversation" aria-busy={busy}>
      <div className="date">Tuesday, January 5, 2027</div>
      {turns.map((turn,i) => <Answer key={i} turn={turn} inspect={id => inspect(i, id)} />)}
      {busy && <p role="status">Checking records…</p>}
      {error && <p role="alert">{error}</p>}
    </div>
    <footer>
      <div className="suggestions">{latest?.suggestions.map(q =>
        <button key={q} disabled={busy} onClick={() => submit(q)}>{q}</button>)}</div>
      <form onSubmit={e => { e.preventDefault(); submit(draft) }}>
        <input aria-label="Ask Scout" placeholder="Ask Scout about your funds…" maxLength={500}
          value={draft} onChange={e => setDraft(e.target.value)} />
        <button type="submit" aria-label="Send question" disabled={busy || !draft.trim()}><ArrowUp/></button>
      </form>
      <div className="note">Fictional account · Read-only demo</div>
    </footer>
  </main>
}
