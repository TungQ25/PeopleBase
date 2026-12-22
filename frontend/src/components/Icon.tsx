import type { SVGProps } from 'react'

export type IconName =
  | 'dashboard'
  | 'employees'
  | 'departments'
  | 'positions'
  | 'accounts'
  | 'profile'
  | 'logout'
  | 'menu'
  | 'plus'
  | 'edit'
  | 'arrowLeft'
  | 'search'
  | 'chevronRight'
  | 'briefcase'
  | 'building'
  | 'shield'
  | 'user'
  | 'mail'
  | 'phone'
  | 'calendar'
  | 'calendarDays'
  | 'clipboardCheck'
  | 'receipt'
  | 'location'
  | 'copy'
  | 'check'
  | 'close'
  | 'tasks'
  | 'clock'
  | 'document'
  | 'wallet'
  | 'target'
  | 'chart'
  | 'transfer'

const paths: Record<IconName, string[]> = {
  tasks: ['m3 6 2 2 4-4', 'M13 6h8', 'm3 16 2 2 4-4', 'M13 16h8'],
  clock: ['M12 8v4l3 2', 'M22 12a10 10 0 1 0-20 0 10 10 0 0 0 20 0'],
  document: ['M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8Z', 'M14 2v6h6', 'M8 13h8', 'M8 17h6'],
  wallet: ['M20 7V4H5a2 2 0 0 0 0 4h15v12H5a2 2 0 0 1-2-2V6', 'M16 12h6v4h-6z'],
  target: ['M22 12a10 10 0 1 0-20 0 10 10 0 0 0 20 0', 'M18 12a6 6 0 1 0-12 0 6 6 0 0 0 12 0', 'M14 12a2 2 0 1 0-4 0 2 2 0 0 0 4 0'],
  chart: ['M4 20v-6', 'M10 20V8', 'M16 20V4', 'M22 20V10'],
  transfer: ['M3 7h17', 'm16 3 4 4-4 4', 'M21 17H4', 'm8 13-4 4 4 4'],
  dashboard: ['M3 3h7v7H3z', 'M14 3h7v4h-7z', 'M14 11h7v10h-7z', 'M3 14h7v7H3z'],
  employees: ['M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2', 'M9 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8Z', 'M22 21v-2a4 4 0 0 0-3-3.87', 'M16 3.13a4 4 0 0 1 0 7.75'],
  departments: ['M3 21h18', 'M6 21V7l6-4 6 4v14', 'M9 10h1', 'M14 10h1', 'M9 14h1', 'M14 14h1', 'M10 21v-3h4v3'],
  positions: ['M9 11l3 3L22 4', 'M21 12v7a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h11'],
  accounts: ['M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10Z', 'M9 12l2 2 4-4'],
  profile: ['M20 21a8 8 0 0 0-16 0', 'M12 13a5 5 0 1 0 0-10 5 5 0 0 0 0 10Z'],
  logout: ['M10 17l5-5-5-5', 'M15 12H3', 'M21 19V5a2 2 0 0 0-2-2h-6'],
  menu: ['M4 6h16', 'M4 12h16', 'M4 18h16'],
  plus: ['M12 5v14', 'M5 12h14'],
  edit: ['M12 20h9', 'M16.5 3.5a2.12 2.12 0 0 1 3 3L7 19l-4 1 1-4Z'],
  arrowLeft: ['M19 12H5', 'm12 19-7-7 7-7'],
  search: ['M21 21l-4.35-4.35', 'M11 18a7 7 0 1 0 0-14 7 7 0 0 0 0 14Z'],
  chevronRight: ['m9 18 6-6-6-6'],
  briefcase: ['M4 7h16a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V9a2 2 0 0 1 2-2Z', 'M9 7V4h6v3', 'M2 12h20'],
  building: ['M3 21h18', 'M6 21V3h12v18', 'M9 7h2', 'M13 7h2', 'M9 11h2', 'M13 11h2', 'M9 15h2', 'M13 15h2'],
  shield: ['M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10Z'],
  user: ['M20 21a8 8 0 0 0-16 0', 'M12 13a5 5 0 1 0 0-10 5 5 0 0 0 0 10Z'],
  mail: ['M4 4h16a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2Z', 'm22 6-10 7L2 6'],
  phone: ['M22 16.92v3a2 2 0 0 1-2.18 2 19.79 19.79 0 0 1-8.63-3.07 19.5 19.5 0 0 1-6-6A19.79 19.79 0 0 1 2.12 4.2 2 2 0 0 1 4.11 2h3a2 2 0 0 1 2 1.72c.13.96.36 1.9.7 2.8a2 2 0 0 1-.45 2.11L8.09 8.91a16 16 0 0 0 6 6l1.28-1.28a2 2 0 0 1 2.11-.45c.9.34 1.84.57 2.8.7A2 2 0 0 1 22 16.92Z'],
  calendar: ['M3 5h18v16H3z', 'M16 3v4', 'M8 3v4', 'M3 10h18'],
  calendarDays: ['M5 5h14a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2Z', 'M16 3v4M8 3v4M3 10h18', 'M8 14h.01M12 14h.01M16 14h.01M8 17h.01M12 17h.01M16 17h.01'],
  clipboardCheck: ['M9 5H6a2 2 0 0 0-2 2v13a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7a2 2 0 0 0-2-2h-3', 'M9 2h6v5H9z', 'm8 14 3 3 5-6'],
  receipt: ['M5 22V3l3 2 4-2 4 2 3-2v19l-3-2-4 2-4-2Z', 'M9 10h6M9 14h6'],
  location: ['M20 10c0 5-8 12-8 12S4 15 4 10a8 8 0 1 1 16 0Z', 'M12 13a3 3 0 1 0 0-6 3 3 0 0 0 0 6Z'],
  copy: ['M8 8h12v12H8z', 'M4 16H3V3h13v1'],
  check: ['m5 12 4 4L19 6'],
  close: ['M18 6 6 18', 'm6 6 12 12'],
}

export function Icon({ name, ...props }: SVGProps<SVGSVGElement> & { name: IconName }) {
  return (
    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" {...props}>
      {paths[name].map((path) => <path d={path} key={path} />)}
    </svg>
  )
}
