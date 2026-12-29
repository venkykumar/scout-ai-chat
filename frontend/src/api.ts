export interface Scenario { id: string; label: string; question: string }
export interface Source { id: string; name: string; tool: string; facts: Record<string, string | number> }
export interface Step { title: string; summary: string; detail: string; sources: string[]; stopped: boolean }
export interface Reply {
  status: string; answer: string; suggestions: string[]; trace: Step[]; evidence: Source[];
  modelCalls: number; provider: string;
  handoff: {team: string; reason: string; nextAction: string; sources: string[]} | null
}
export interface Turn { question: string; reply: Reply }

export async function request<T>(path: string, body?: object): Promise<T> {
  const response = await fetch('/api/' + path, body ? {
    method: 'POST', headers: {'Content-Type':'application/json'}, body: JSON.stringify(body)
  } : {})
  if (!response.ok) throw new Error('Request failed')
  return response.json()
}

export const usd = (value: number) => value.toLocaleString('en-US', {
  style: 'currency', currency: 'USD', maximumFractionDigits: 0
})
