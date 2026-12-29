import { useState, useEffect } from 'react'
import { createRoot } from 'react-dom/client'
import { Compass, RotateCw } from 'lucide-react'
import { Conversation } from './Conversation'
import { Inspector } from './Inspector'
import { Reply, Scenario, Turn, request } from './api'
import './style.css'

function App() {
  const [examples,setExamples] = useState<Scenario[]>([])
  const [selected,setSelected] = useState('')
  const [turns,setTurns] = useState<Turn[]>([])
  const [busy,setBusy] = useState(true)
  const [error,setError] = useState('')
  const [active,setActive] = useState(0)
  const [tab,setTab] = useState('Execution trace')
  const [source,setSource] = useState<string>()
  const [open,setOpen] = useState(false)
  const [resetKey,setResetKey] = useState(0)
  const reply = turns[active]?.reply

  function inspect(index: number, id?: string, show = true) {
    setActive(index)
    setSource(id)
    setTab(id ? 'Evidence' : 'Execution trace')
    setOpen(show)
  }

  async function ask(question: string, scenario = selected, reset = false) {
    setBusy(true)
    setError('')
    if (reset) {
      setResetKey(n => n+1)
      setSelected(scenario)
      setTurns([])
      inspect(0, undefined, false)
    }
    try {
      const answer = await request<Reply>('chat', {scenario, question, reset})
      const history = reset ? [] : turns
      setTurns([...history, {question, reply: answer}])
      inspect(history.length, undefined, false)
    } catch {
      setError('Scout couldn’t reach the server. Try again or reset the scenario.')
    } finally { setBusy(false) }
  }

  function change(id: string) {
    const scenario = examples.find(s => s.id === id)
    if (scenario) void ask(scenario.question, id, true)
    else location.reload()
  }

  useEffect(() => {
    request<Scenario[]>('scenarios').then(list => {
      setExamples(list)
      void ask(list[0].question, list[0].id, true)
    }).catch(() => { setError('Scenarios unavailable. Use Reset to retry.'); setBusy(false) })
  }, [])

  return <>
    <header>
      <h1><Compass/>Scout</h1><span className="subtitle">Support simulator</span>
      <span className="mode">{reply?.provider === 'local' ? 'Local mode' : reply?.provider === 'openai' ? 'OpenAI' : reply ? 'Anthropic' : ''}</span>
      <button className="reset" onClick={() => change(selected)} disabled={busy}><RotateCw/>Reset</button>
    </header>
    <div className="workspace">
      <Conversation key={resetKey} examples={examples} selected={selected} change={change} turns={turns}
        busy={busy} error={error} send={q => void ask(q)} inspect={inspect}/>
      {reply && <Inspector key={active + tab + source} reply={reply} tab={tab} source={source}
        open={open} setTab={setTab} close={() => setOpen(false)} />}
    </div>
  </>
}

createRoot(document.getElementById('root')!).render(<App/>)
