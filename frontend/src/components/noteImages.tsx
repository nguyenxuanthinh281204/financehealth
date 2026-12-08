import { useEffect, useRef, useState, type DragEvent } from 'react'
import { createPortal } from 'react-dom'
import { useQueryClient, type QueryClient } from '@tanstack/react-query'
import { Loader2, X } from 'lucide-react'
import { api } from '../api/client'
import type { Note, NoteImage, NotesBoard } from '../api/types'
import { keys } from '../lib/queries'

/* ---------- Chuẩn bị ảnh trước khi tải lên ---------- */

const MAX_SIDE = 2048
const MAX_BYTES = 10 * 1024 * 1024
export const MAX_IMAGES = 20
const ACCEPTED = ['image/jpeg', 'image/png', 'image/webp', 'image/gif']

type Prepared = { blob: Blob; width?: number; height?: number }

function encode(canvas: HTMLCanvasElement, type: string, quality: number) {
  return new Promise<Blob | null>((resolve) => canvas.toBlob(resolve, type, quality))
}

/**
 * Thu nhỏ ảnh còn cạnh dài tối đa 2048px và nén WEBP (Safari cũ không nén được WEBP thì dùng JPEG).
 * Ảnh chụp màn hình dán từ clipboard thường là PNG vài MB, sau khi nén còn vài trăm KB.
 * GIF giữ nguyên để không mất chuyển động.
 */
export async function prepareImage(file: File): Promise<Prepared> {
  let bitmap: ImageBitmap
  try {
    bitmap = await createImageBitmap(file)
  } catch {
    if (!ACCEPTED.includes(file.type)) throw new Error('Không đọc được ảnh này (chỉ nhận JPG, PNG, WEBP, GIF)')
    return { blob: file }
  }
  const { width, height } = bitmap
  if (file.type === 'image/gif') {
    bitmap.close()
    return { blob: file, width, height }
  }
  const scale = Math.min(1, MAX_SIDE / Math.max(width, height))
  const w = Math.max(1, Math.round(width * scale))
  const h = Math.max(1, Math.round(height * scale))
  const canvas = document.createElement('canvas')
  canvas.width = w
  canvas.height = h
  const ctx = canvas.getContext('2d')
  if (!ctx) {
    bitmap.close()
    return { blob: file, width, height }
  }
  ctx.drawImage(bitmap, 0, 0, w, h)
  bitmap.close()
  let blob = await encode(canvas, 'image/webp', 0.85)
  if (!blob || blob.type !== 'image/webp') {
    // JPEG không có nền trong suốt: lót nền trắng
    ctx.globalCompositeOperation = 'destination-over'
    ctx.fillStyle = '#fff'
    ctx.fillRect(0, 0, w, h)
    blob = await encode(canvas, 'image/jpeg', 0.85)
  }
  // Ảnh gốc đã nhỏ hơn bản nén (hiếm) thì giữ bản gốc
  if (!blob || (ACCEPTED.includes(file.type) && scale === 1 && file.size <= blob.size)) return { blob: file, width, height }
  return { blob, width: w, height: h }
}

/** Lấy file ảnh từ clipboard / kéo thả. */
export function imageFiles(data: DataTransfer | null): File[] {
  if (!data) return []
  const out: File[] = []
  for (const item of Array.from(data.items ?? [])) {
    if (item.kind === 'file' && item.type.startsWith('image/')) {
      const f = item.getAsFile()
      if (f) out.push(f)
    }
  }
  if (out.length) return out
  return Array.from(data.files ?? []).filter((f) => f.type.startsWith('image/'))
}

async function uploadOne(noteId: number, file: File): Promise<Note> {
  const { blob, width, height } = await prepareImage(file)
  if (blob.size > MAX_BYTES) throw new Error('Ảnh tối đa 10 MB')
  const fd = new FormData()
  const ext = blob.type.split('/')[1] ?? 'png'
  fd.append('file', blob, `anh.${ext}`)
  if (width) fd.append('width', String(width))
  if (height) fd.append('height', String(height))
  return api.post<Note>(`/api/notes/${noteId}/images`, fd)
}

/** Chỉ cập nhật danh sách ảnh của ghi chú, không đè chữ đang gõ dở. */
function setImages(qc: QueryClient, note: Note) {
  qc.setQueryData<NotesBoard>(keys.notes, (b) => b && {
    ...b,
    notes: b.notes.map((n) => (n.id === note.id ? { ...n, images: note.images, updatedAt: note.updatedAt } : n)),
  })
}

/** Tải lần lượt để giữ đúng thứ tự dán. Trả về lỗi đầu tiên (nếu có), các ảnh khác vẫn được tải. */
export async function uploadImages(qc: QueryClient, noteId: number, files: File[], onDone?: (f: File) => void) {
  let error: Error | null = null
  for (const f of files) {
    try {
      setImages(qc, await uploadOne(noteId, f))
    } catch (e) {
      error ??= e instanceof Error ? e : new Error('Không tải được ảnh')
    }
    onDone?.(f)
  }
  return error
}

/* ---------- Ảnh đang tải (xem trước bằng file trên máy) ---------- */

export type Pending = { key: string; file: File; url: string }

export function usePending() {
  const [pending, setPending] = useState<Pending[]>([])
  const ref = useRef(pending)
  ref.current = pending
  useEffect(() => () => ref.current.forEach((p) => URL.revokeObjectURL(p.url)), [])
  const add = (files: File[]) => {
    const added = files.map((file) => ({ key: Math.random().toString(36).slice(2), file, url: URL.createObjectURL(file) }))
    setPending((p) => [...p, ...added])
    return added
  }
  const remove = (file: File) => setPending((p) => p.filter((x) => {
    if (x.file !== file) return true
    URL.revokeObjectURL(x.url)
    return false
  }))
  const clear = () => setPending((p) => { p.forEach((x) => URL.revokeObjectURL(x.url)); return [] })
  return { pending, add, remove, clear }
}

/** Ghi chú đã có: dán/chọn ảnh thì tải lên ngay, hiện ảnh mờ kèm vòng quay trong lúc chờ. */
export function useNoteImageUpload(noteId: number, count: number) {
  const qc = useQueryClient()
  const { pending, add, remove } = usePending()
  const [error, setError] = useState<Error | null>(null)
  const upload = async (files: File[]) => {
    const room = MAX_IMAGES - count - pending.length
    if (room <= 0) return setError(new Error(`Mỗi ghi chú tối đa ${MAX_IMAGES} ảnh`))
    setError(room < files.length ? new Error(`Mỗi ghi chú tối đa ${MAX_IMAGES} ảnh`) : null)
    const added = add(files.slice(0, room))
    const err = await uploadImages(qc, noteId, added.map((p) => p.file), remove)
    if (err) setError(err)
  }
  const removeImage = async (img: NoteImage) => {
    const prev = qc.getQueryData<NotesBoard>(keys.notes)
    qc.setQueryData<NotesBoard>(keys.notes, (b) => b && {
      ...b, notes: b.notes.map((n) => (n.id === noteId ? { ...n, images: n.images.filter((i) => i.id !== img.id) } : n)),
    })
    try {
      setImages(qc, await api.del<Note>(`/api/notes/${noteId}/images/${img.id}`))
    } catch (e) {
      if (prev) qc.setQueryData(keys.notes, prev)
      setError(e instanceof Error ? e : new Error('Không xóa được ảnh'))
    }
  }
  return { pending, upload, removeImage, error }
}

/** Dán ảnh ở bất kỳ đâu khi ô soạn đang mở. Có chữ đi kèm (copy từ Word...) thì vẫn để chữ được dán bình thường. */
export function usePasteImages(enabled: boolean, onFiles: (files: File[]) => void) {
  const cb = useRef(onFiles)
  cb.current = onFiles
  useEffect(() => {
    if (!enabled) return
    const onPaste = (e: ClipboardEvent) => {
      const files = imageFiles(e.clipboardData)
      if (!files.length) return
      if (!e.clipboardData?.getData('text/plain')) e.preventDefault()
      cb.current(files)
    }
    document.addEventListener('paste', onPaste)
    return () => document.removeEventListener('paste', onPaste)
  }, [enabled])
}

/** Kéo thả ảnh vào ô soạn. */
export function useDropImages(onFiles: (files: File[]) => void) {
  const [over, setOver] = useState(false)
  const depth = useRef(0)
  const hasFiles = (e: DragEvent) => Array.from(e.dataTransfer.types).includes('Files')
  return {
    over,
    props: {
      onDragEnter: (e: DragEvent) => { if (!hasFiles(e)) return; e.preventDefault(); depth.current++; setOver(true) },
      onDragOver: (e: DragEvent) => { if (hasFiles(e)) e.preventDefault() },
      onDragLeave: () => { depth.current = Math.max(0, depth.current - 1); if (!depth.current) setOver(false) },
      onDrop: (e: DragEvent) => {
        if (!hasFiles(e)) return
        e.preventDefault()
        depth.current = 0
        setOver(false)
        const files = imageFiles(e.dataTransfer)
        if (files.length) onFiles(files)
      },
    },
  }
}

/* ---------- Hiển thị ---------- */

/**
 * Link ảnh có chữ ký đổi mỗi lần tải lại danh sách ghi chú; giữ link cũ (còn hạn 60 phút)
 * để trình duyệt dùng lại ảnh đã tải, không nháy ảnh.
 */
const urlCache = new Map<number, { url: string; at: number }>()
const URL_REUSE_MS = 45 * 60_000
function stableUrl(img: NoteImage) {
  const hit = urlCache.get(img.id)
  if (hit && Date.now() - hit.at < URL_REUSE_MS) return hit.url
  urlCache.set(img.id, { url: img.url, at: Date.now() })
  return img.url
}

type Tile = { key: string; url: string; width?: number; height?: number; image?: NoteImage; pending?: Pending }

const ratio = (t: Tile) => (t.width && t.height ? t.width / t.height : 4 / 3)

/** Chia ảnh thành hàng (tối đa 3 ảnh/hàng) như Keep; mỗi ảnh trong hàng rộng theo tỉ lệ, cùng chiều cao. */
function rows(tiles: Tile[]) {
  const out: Tile[][] = []
  const n = tiles.length
  let i = 0
  // 4 ảnh: 2 + 2; còn lại: 3 + 3 + ... phần dư dồn lên đầu
  const first = n === 4 ? 2 : n % 3 || 3
  out.push(tiles.slice(0, first))
  i = first
  while (i < n) {
    const size = n === 4 ? 2 : 3
    out.push(tiles.slice(i, i + size))
    i += size
  }
  return n ? out : []
}

/**
 * pending: ảnh chưa có trên máy chủ. uploading = true thì hiện mờ kèm vòng quay (đang tải);
 * false (ô soạn ghi chú mới) thì hiện bình thường, tải lên khi đóng ô soạn.
 */
export function NoteImages({ images, pending = [], uploading = true, variant, onRemove, onRemovePending, onOpen, max }: {
  images: NoteImage[]; pending?: Pending[]; uploading?: boolean; variant: 'card' | 'editor'
  onRemove?: (img: NoteImage) => void; onRemovePending?: (p: Pending) => void; onOpen?: (img: NoteImage) => void; max?: number
}) {
  const tiles: Tile[] = [
    ...images.map((image) => ({ key: `i${image.id}`, url: stableUrl(image), width: image.width, height: image.height, image })),
    ...pending.map((p) => ({ key: p.key, url: p.url, pending: p })),
  ]
  if (!tiles.length) return null
  const shown = max ? tiles.slice(0, max) : tiles
  const hidden = tiles.length - shown.length
  const all = rows(shown)
  return (
    <div className={`note-images is-${variant}`}>
      {all.map((row, r) => (
        <div key={r} className="note-images-row">
          {row.map((t, idx) => {
            const last = r === all.length - 1 && idx === row.length - 1
            const single = shown.length === 1
            const loading = !!t.pending && uploading
            return (
              <div key={t.key} className={`note-img${loading ? ' loading' : ''}`}
                style={{ flexGrow: ratio(t), aspectRatio: single ? String(Math.max(ratio(t), variant === 'card' ? 0.75 : 0.5)) : String(ratio(t)) }}>
                <img src={t.url} alt="" loading="lazy" draggable={false}
                  onClick={variant === 'editor' && t.image && onOpen ? () => onOpen(t.image!) : undefined} />
                {loading && <span className="note-img-spin"><Loader2 size={22} /></span>}
                {last && hidden > 0 && <span className="note-img-more">+{hidden}</span>}
                {variant === 'editor' && t.image && onRemove && (
                  <button type="button" className="note-img-del" aria-label="Xóa ảnh" title="Xóa ảnh"
                    onClick={(e) => { e.stopPropagation(); onRemove(t.image!) }}>
                    <X size={16} />
                  </button>
                )}
                {variant === 'editor' && t.pending && !uploading && onRemovePending && (
                  <button type="button" className="note-img-del" aria-label="Bỏ ảnh" title="Bỏ ảnh"
                    onClick={(e) => { e.stopPropagation(); onRemovePending(t.pending!) }}>
                    <X size={16} />
                  </button>
                )}
              </div>
            )
          })}
        </div>
      ))}
    </div>
  )
}

/** Xem ảnh toàn màn hình; bấm bất kỳ đâu hoặc Esc để đóng. */
export function ImageViewer({ image, onClose }: { image: NoteImage; onClose: () => void }) {
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') { e.stopImmediatePropagation(); onClose() }
    }
    document.addEventListener('keydown', onKey, true)
    return () => document.removeEventListener('keydown', onKey, true)
  }, [onClose])
  return createPortal(
    <div className="image-viewer" role="dialog" aria-modal="true" aria-label="Xem ảnh"
      onClick={(e) => { e.stopPropagation(); onClose() }}>
      <img src={stableUrl(image)} alt="" />
      <button type="button" className="image-viewer-close" aria-label="Đóng"><X size={22} /></button>
    </div>,
    document.body,
  )
}

/** Ước lượng chiều cao phần ảnh trên thẻ (cột ~220px) cho lưới masonry. */
export function estimateImages(images: NoteImage[], max = 6) {
  const tiles: Tile[] = images.slice(0, max).map((image) => ({ key: '', url: '', width: image.width, height: image.height }))
  if (tiles.length === 1) return Math.min(220 / Math.max(ratio(tiles[0]), 0.75), 300)
  return rows(tiles).reduce((h, row) => h + 220 / row.reduce((s, t) => s + ratio(t), 0), 0)
}
