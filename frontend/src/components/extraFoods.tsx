import { useState, type FormEvent } from 'react'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { Plus, Trash2, Utensils } from 'lucide-react'
import { api } from '../api/client'
import type { ExtraDay, ExtraFood, ExtraFoodInput, ExtraMeal, ExtraRecent, MacroTotals } from '../api/types'
import { useExtraFoods, useExtraRecent } from '../lib/queries'
import { EXTRA_MEALS, isoDate, mealByHour, num } from '../lib/format'
import { ErrorText, Segmented, Sheet } from './ui'

const ORDER: ExtraMeal[] = ['BREAKFAST', 'LUNCH', 'DINNER', 'SNACK']

export const addMacros = (a: MacroTotals, b?: MacroTotals): MacroTotals =>
  b ? { kcal: a.kcal + b.kcal, protein: a.protein + b.protein, carbs: a.carbs + b.carbs, fat: a.fat + b.fat } : a

/** Cập nhật mọi nơi dùng món ăn ngoài của ngày sau khi lưu/xóa */
function useOnSaved() {
  const qc = useQueryClient()
  return (d: ExtraDay) => {
    qc.setQueryData(['extra', d.date], d)
    qc.invalidateQueries({ queryKey: ['extra'] })
    qc.invalidateQueries({ queryKey: ['summary'] })
  }
}

function macroText(f: { kcal?: number; protein?: number; carbs?: number; fat?: number }) {
  const parts: string[] = []
  if (f.protein != null) parts.push(`Đ ${num(f.protein)}`)
  if (f.carbs != null) parts.push(`C ${num(f.carbs)}`)
  if (f.fat != null) parts.push(`B ${num(f.fat)}`)
  return parts
}

/** Thẻ "Ăn ngoài thực đơn" của một ngày, đặt dưới các bữa trong thực đơn. */
export function ExtraFoodsCard({ date }: { date: string }) {
  const extra = useExtraFoods(date)
  const [editing, setEditing] = useState<ExtraFood | 'new' | null>(null)
  const items = [...(extra.data?.items ?? [])].sort((a, b) => ORDER.indexOf(a.meal) - ORDER.indexOf(b.meal))
  const total = extra.data?.total
  const unknown = items.filter((i) => i.kcal == null).length

  return (
    <div className="card extra-card" style={{ marginTop: 12 }}>
      <div className="card-head">
        <h2><Utensils size={18} style={{ verticalAlign: -3 }} /> Ăn ngoài thực đơn</h2>
        {items.length > 0 && <span className="small muted tnum">+{num(total?.kcal ?? 0)} kcal</span>}
      </div>
      {items.length === 0 ? (
        <div className="small muted" style={{ padding: '4px 0 10px' }}>
          Ăn thêm món gì ngoài thực đơn thì ghi vào đây, calo sẽ được cộng vào tổng của ngày.
        </div>
      ) : (
        <div className="extra-list">
          {items.map((i) => (
            <button key={i.id} type="button" className="extra-item" onClick={() => setEditing(i)}>
              <span className="extra-emoji" aria-hidden>{EXTRA_MEALS[i.meal].emoji}</span>
              <span className="grow">
                <span className="extra-name">{i.name}</span>
                <span className="macro-pills" style={{ marginTop: 2 }}>
                  <span className="muted">{EXTRA_MEALS[i.meal].label}</span>
                  {macroText(i).map((t) => <span key={t}>{t}</span>)}
                </span>
              </span>
              <b className="tnum small">{i.kcal != null ? `${num(i.kcal)} kcal` : <span className="muted">? kcal</span>}</b>
            </button>
          ))}
        </div>
      )}
      {total && items.length > 0 && (total.protein + total.carbs + total.fat > 0) && (
        <div className="macro-pills" style={{ marginTop: 8 }}>
          <span className="p">Đ +{num(total.protein)}g</span>
          <span className="c">C +{num(total.carbs)}g</span>
          <span className="f">B +{num(total.fat)}g</span>
        </div>
      )}
      {unknown > 0 && (
        <p className="small muted" style={{ marginTop: 8 }}>{unknown} món chưa có calo, chạm vào món để ước lượng thêm.</p>
      )}
      <button className="btn secondary block" style={{ marginTop: 12 }} onClick={() => setEditing('new')}>
        <Plus size={18} /> Thêm món đã ăn
      </button>
      {editing && <ExtraFoodSheet date={date} item={editing === 'new' ? undefined : editing} onClose={() => setEditing(null)} />}
    </div>
  )
}

const toInput = (v?: number) => (v == null ? '' : String(v))
const parse = (v: string) => {
  const s = v.replace(',', '.').trim()
  if (!s) return undefined
  const n = Number(s)
  return Number.isFinite(n) && n >= 0 ? n : undefined
}

export function ExtraFoodSheet({ date, item, onClose }: { date: string; item?: ExtraFood; onClose: () => void }) {
  const onSaved = useOnSaved()
  const [day, setDay] = useState(item?.date ?? date)
  const [meal, setMeal] = useState<ExtraMeal>(item?.meal ?? (date === isoDate() ? mealByHour() : 'SNACK'))
  const [name, setName] = useState(item?.name ?? '')
  const [kcal, setKcal] = useState(toInput(item?.kcal))
  const [protein, setProtein] = useState(toInput(item?.protein))
  const [carbs, setCarbs] = useState(toInput(item?.carbs))
  const [fat, setFat] = useState(toInput(item?.fat))
  const recent = useExtraRecent(!item)

  const p = parse(protein), c = parse(carbs), f = parse(fat)
  const autoKcal = p != null || c != null || f != null ? Math.round((p ?? 0) * 4 + (c ?? 0) * 4 + (f ?? 0) * 9) : null

  const pick = (r: ExtraRecent) => {
    setName(r.name)
    setKcal(toInput(r.kcal)); setProtein(toInput(r.protein)); setCarbs(toInput(r.carbs)); setFat(toInput(r.fat))
  }

  const save = useMutation({
    mutationFn: () => {
      const body: ExtraFoodInput = { date: day, meal, name: name.trim(), kcal: parse(kcal), protein: p, carbs: c, fat: f }
      return item ? api.put<ExtraDay>(`/api/extra-foods/${item.id}`, body) : api.post<ExtraDay>('/api/extra-foods', body)
    },
    onSuccess: (d) => { onSaved(d); onClose() },
  })
  const remove = useMutation({
    mutationFn: () => api.del<ExtraDay>(`/api/extra-foods/${item!.id}`),
    onSuccess: (d) => { onSaved(d); onClose() },
  })
  const submit = (e: FormEvent) => { e.preventDefault(); if (name.trim()) save.mutate() }
  const chips = (recent.data ?? []).filter((r) => r.name.toLowerCase() !== name.trim().toLowerCase()).slice(0, 8)

  return (
    <Sheet title={item ? 'Sửa món ăn ngoài' : 'Món ăn ngoài thực đơn'} onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <label className="field"><span>Tên món</span>
          <input className="input" value={name} onChange={(e) => setName(e.target.value)} maxLength={120} required
            autoFocus={!item} placeholder="VD: Phở bò, trà sữa, bánh tráng trộn" enterKeyHint="done" />
        </label>
        {chips.length > 0 && (
          <div className="field"><span>Đã ăn gần đây</span>
            <div className="chips">
              {chips.map((r) => (
                <button type="button" key={r.name} className="chip" onClick={() => pick(r)}>
                  {r.name}{r.kcal != null && <span className="muted small tnum">{num(r.kcal)}</span>}
                </button>
              ))}
            </div>
          </div>
        )}
        <div className="field"><span>Bữa</span>
          <Segmented value={meal} onChange={setMeal}
            options={(Object.keys(EXTRA_MEALS) as ExtraMeal[]).map((m) => ({ value: m, label: EXTRA_MEALS[m].short }))} />
        </div>
        <div className="field">
          <span>Dinh dưỡng ước lượng <i className="muted" style={{ fontWeight: 400 }}>(không bắt buộc)</i></span>
          <div className="extra-macros">
            <label className="input-suffix extra-kcal">
              <input className="input tnum" inputMode="decimal" value={kcal} onChange={(e) => setKcal(e.target.value)}
                placeholder={autoKcal != null ? String(autoKcal) : 'Calo'} aria-label="Calo" />
              <em>kcal</em>
            </label>
            {([['Đạm', protein, setProtein], ['Tinh bột', carbs, setCarbs], ['Béo', fat, setFat]] as const).map(([label, v, set]) => (
              <label key={label} className="input-suffix">
                <input className="input tnum" inputMode="decimal" value={v} onChange={(e) => set(e.target.value)}
                  placeholder={label} aria-label={`${label} (g)`} />
                <em>g</em>
              </label>
            ))}
          </div>
          <small className="muted">
            {autoKcal != null && !kcal ? `Bỏ trống calo thì tính từ macro: ≈ ${num(autoKcal)} kcal.` : 'Chỉ cần tên món cũng được, có thể thêm calo sau.'}
          </small>
        </div>
        {item && (
          <label className="field"><span>Ngày</span>
            <input className="input" type="date" value={day} max={isoDate()} onChange={(e) => setDay(e.target.value)} required />
          </label>
        )}
        <ErrorText error={save.error ?? remove.error} />
        <div className="row">
          {item && (
            <button type="button" className="btn danger" onClick={() => remove.mutate()} disabled={remove.isPending} aria-label="Xóa món">
              <Trash2 size={18} />
            </button>
          )}
          <button className="btn grow" disabled={save.isPending || !name.trim()}>{save.isPending ? 'Đang lưu…' : item ? 'Lưu' : 'Thêm món'}</button>
        </div>
      </form>
    </Sheet>
  )
}
