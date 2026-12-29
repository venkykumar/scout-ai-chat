import { Check, ChevronDown, Database, Download, File, Info, X } from 'lucide-react'
import { Reply, Step, Source, usd } from './api'

const tools: Record<string, [string, typeof File]> = {
  A1: ['Accounts API', Database], D1: ['Deposits API', Download],
  P1: ['Policy search', File], M1: ['Margin API', Database]
}

function TraceStep({step, sources}: {step: Step; sources: Source[]}) {
  return <li className={step.stopped ? 'stopped' : ''}>
    <span className="node">{step.stopped ? <Info/> : <Check/>}</span>
    <details>
      <summary>
        <span className="spread">{step.title}<ChevronDown/></span>
        {step.summary && <span className={/^[A-Z_]+$/.test(step.summary) ? 'mono' : ''}>{step.summary}</span>}
        {step.sources.length > 1 && !step.stopped && <span className="reads">{step.sources.map(id => {
          const [label, Icon] = tools[id]
          return <span key={id}><Icon/>{label}<code>{sources.some(s => s.id === id) ? id : 'No match'}</code></span>
        })}</span>}
      </summary>
      {step.title === 'HTTP requests'
        ? <div className="requests">{step.detail.split('\n').map(line => <code key={line}>{line}</code>)}</div>
        : <p>{step.detail}</p>}
    </details>
  </li>
}

function Evidence({source, selected}: {source: Source; selected: boolean}) {
  return <section className={'record' + (selected ? ' highlighted' : '')}>
    <h2><code>{source.id}</code>{source.tool}</h2>
    <dl>{Object.entries(source.facts).sort(([a], [b]) => a.localeCompare(b)).map(([key,value]) =>
      <div key={key}><dt>{key}</dt><dd>{typeof value === 'number' ? usd(value) : value}</dd></div>
    )}</dl>
  </section>
}

interface Props {
  reply: Reply; tab: string; source?: string; open: boolean;
  setTab: (value: string) => void; close: () => void
}

export function Inspector({reply, tab, source, open, setTab, close}: Props) {
  const verified = reply.status === 'Verified'
  return <aside className={open ? 'open' : ''} aria-label="Answer inspector">
    <nav aria-label="Answer details">
      {['Execution trace','Evidence'].map(label => <button key={label}
        aria-pressed={tab === label} onClick={() => setTab(label)}>{label}</button>)}
      <button className="close" aria-label="Back to chat" onClick={close}><X/></button>
    </nav>
    {tab === 'Execution trace' ? <>
      <div className="status spread">
        <strong className={verified ? 'verified' : ''}>{verified ? <Check/> : <Info/>}{reply.status}</strong>
        <span>{reply.modelCalls} model call{reply.modelCalls !== 1 && 's'}</span>
      </div>
      <ol>{reply.trace.map((step,i) => <TraceStep key={i} step={step} sources={reply.evidence}/>)}</ol>
    </> : <div className="records">
      {reply.evidence.length === 0 && <p>No verified records for this turn.</p>}
      {[...reply.evidence].sort((a,b) => Number(b.id === source) - Number(a.id === source))
        .map(s => <Evidence key={s.id} source={s} selected={source === s.id}/>)}
    </div>}
  </aside>
}
