import React, { useEffect, useState } from 'react'

interface AppIconProps {
  name?: string
  className?: string
  size?: number
}

const STATIC_ICON_MAP: Record<string, string> = {
  // IDEs & Dev Tools
  'antigravity ide': '/icons/apps/antigravity ide.png',
  'antigravity': '/icons/apps/antigravity ide.png',
  'agy': '/icons/apps/antigravity ide.png',
  'cursor': '/icons/apps/antigravity ide.png',
  'visual studio code': '/icons/apps/code.png',
  'vscode': '/icons/apps/code.png',
  'code': '/icons/apps/code.png',
  'python': '/icons/apps/python.png',
  'java': '/icons/apps/java.png',

  // Browsers
  'google chrome': '/icons/apps/google chrome.png',
  'chrome': '/icons/apps/google chrome.png',
  'msedge': '/icons/apps/msedge.png',
  'edge': '/icons/apps/msedge.png',
  'brave': '/icons/apps/brave.png',

  // Windows Utilities & Shell
  'file explorer': '/icons/apps/file explorer.png',
  'explorer': '/icons/apps/file explorer.png',
  'notepad': '/icons/apps/notepad.png',
  'snipping tool': '/icons/apps/snippingtool.png',
  'snippingtool': '/icons/apps/snippingtool.png',
  'command prompt': '/icons/apps/command prompt.png',
  'cmd': '/icons/apps/command prompt.png',
  'conhost': '/icons/apps/command prompt.png',
  'powershell': '/icons/apps/powershell.png',
  'task manager': '/icons/apps/taskmgr.png',
  'taskmgr': '/icons/apps/taskmgr.png',
  'onedrive': '/icons/apps/onedrive.png',
  'searchhost': '/icons/apps/searchhost.png',
  'shellexperiencehost': '/icons/apps/shellexperiencehost.png',
  'startmenuexperiencehost': '/icons/apps/shellexperiencehost.png',

  // Database & Productivity
  'mongodb compass': '/icons/apps/mongodb compass.png',
  'mongodbcompass': '/icons/apps/mongodb compass.png',
  'mongodb': '/icons/apps/mongodb compass.png',
  'mongod': '/icons/apps/mongod.png',
  'figma': '/icons/apps/figma.png',
  'notion': '/icons/apps/notion.png',

  // Fruits Ecosystem & Web
  'lemon': '/icons/apps/lemon.png',
  'cherry': '/icons/apps/cherry.svg',
  'basket': '/icons/apps/basket.png',
  'youtube music': '/icons/apps/youtube music.png',
  'youtube': '/icons/apps/youtube.png',
  'claude': '/icons/apps/claude.png',
  'chatgpt': '/icons/apps/chatgpt.png',
  'github': '/icons/apps/github.png',
  'reddit': '/icons/apps/reddit.png',
  'spotify': '/icons/apps/spotify.png',
  'discord': '/icons/apps/discord.png',
  'slack': '/icons/apps/slack.png',
}

function resolveStaticIcon(name: string): string {
  if (!name) return ''
  const clean = name.toLowerCase().replace(/\.exe$/i, '').trim()

  if (STATIC_ICON_MAP[clean]) return STATIC_ICON_MAP[clean]

  if (clean.includes('antigravity') || clean.includes('agy')) return '/icons/apps/antigravity ide.png'
  if (clean.includes('chrome')) return '/icons/apps/google chrome.png'
  if (clean.includes('compass') || clean.includes('mongo')) return '/icons/apps/mongodb compass.png'
  if (clean.includes('explorer')) return '/icons/apps/file explorer.png'
  if (clean.includes('notepad')) return '/icons/apps/notepad.png'
  if (clean.includes('snip')) return '/icons/apps/snippingtool.png'
  if (clean.includes('figma')) return '/icons/apps/figma.png'
  if (clean.includes('powershell')) return '/icons/apps/powershell.png'
  if (clean.includes('cmd') || clean.includes('prompt') || clean === 'conhost') return '/icons/apps/command prompt.png'
  if (clean.includes('taskmgr') || clean.includes('task manager')) return '/icons/apps/taskmgr.png'
  if (clean.includes('vscode') || clean.includes('visual studio') || clean === 'code') return '/icons/apps/code.png'
  if (clean.includes('edge')) return '/icons/apps/msedge.png'
  if (clean.includes('brave')) return '/icons/apps/brave.png'
  if (clean.includes('notion')) return '/icons/apps/notion.png'
  if (clean.includes('onedrive')) return '/icons/apps/onedrive.png'
  if (clean.includes('lemon')) return '/icons/apps/lemon.png'
  if (clean.includes('cherry')) return '/icons/apps/cherry.svg'
  if (clean.includes('basket')) return '/icons/apps/basket.png'
  if (clean.includes('searchhost')) return '/icons/apps/searchhost.png'
  if (clean.includes('shellexperiencehost') || clean.includes('startmenuexperiencehost')) return '/icons/apps/shellexperiencehost.png'

  // Default to static app icon if named file exists
  return `/icons/apps/${encodeURIComponent(clean)}.png`
}

export function AppIcon({ name = '', className = '', size = 24 }: AppIconProps) {
  const [stage, setStage] = useState<'static' | 'api' | 'fallback'>('static')
  const [src, setSrc] = useState<string>('')

  useEffect(() => {
    setStage('static')
    setSrc(resolveStaticIcon(name))
  }, [name])

  const handleError = () => {
    if (stage === 'static') {
      // Fallback from static file to dynamic Windows backend extractor
      const clean = name.toLowerCase().replace(/\.exe$/i, '').trim()
      setStage('api')
      setSrc(`/api/v1/activity/icon/${encodeURIComponent(clean)}`)
    } else {
      // If dynamic API extraction also fails, show minimal monogram
      setStage('fallback')
    }
  }

  if (stage !== 'fallback' && src) {
    return (
      <img
        src={src}
        alt={name || 'App'}
        width={size}
        height={size}
        onError={handleError}
        className={`object-contain rounded-md shrink-0 select-none ${className}`}
        loading="eager"
        draggable={false}
      />
    )
  }

  const initial = (name || 'App')
    .replace(/[^a-zA-Z0-9]/g, '')
    .slice(0, 2)
    .toUpperCase() || 'AP'

  return (
    <div
      style={{ width: size, height: size }}
      className={`rounded-lg bg-stone-500/10 dark:bg-stone-500/20 text-stone-700 dark:text-stone-300 flex items-center justify-center font-bold text-[10px] tracking-tight shrink-0 select-none ${className}`}
    >
      {initial}
    </div>
  )
}
