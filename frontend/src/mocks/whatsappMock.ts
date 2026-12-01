/**
 * Mock data adapter ONLY for features explicitly marked
 * [NOT YET IMPLEMENTED IN BACKEND] in API_CONTRACT.md (Section 5.10).
 */

export interface CentralAssistantStatusMock {
  phoneNumber: string;
  connected: boolean;
  commandsToday: number;
  dailyReportTime: string;
}

export interface OwnerCommandLogMock {
  id: string;
  commandText: string;
  outcomeText: string;
  status: 'LOGGED' | 'NEEDS_CONFIRMATION';
  timestampLabel: string;
}

export interface WabaSetupStateMock {
  steps: Array<{ id: string; title: string; completed: boolean }>;
  deliveryRatePercent: number;
}

export const centralAssistantMock: CentralAssistantStatusMock = {
  phoneNumber: '+91 98390 11220',
  connected: true,
  commandsToday: 14,
  dailyReportTime: '09:00 PM IST',
};

export const ownerCommandLogsMock: OwnerCommandLogMock[] = [
  {
    id: 'cmd-1',
    commandText: '"Rahul 1500 UPI"',
    outcomeText: 'Recorded ₹1,500 UPI for Rahul Sharma • 10 mins ago',
    status: 'LOGGED',
    timestampLabel: '10 mins ago',
  },
  {
    id: 'cmd-2',
    commandText: '"Add Priya, 3 months, fee 2500"',
    outcomeText: 'Added 3 Months (01 Dec 2026 – 28 Feb 2027) • 42 mins ago',
    status: 'LOGGED',
    timestampLabel: '42 mins ago',
  },
];

export const wabaSetupMock: WabaSetupStateMock = {
  deliveryRatePercent: 94,
  steps: [
    { id: 'meta-auth', title: 'Connect Meta Business Portfolio', completed: true },
    { id: 'phone-verify', title: 'Verify Gym WhatsApp Number via OTP', completed: true },
    { id: 'templates', title: 'Sync 7d / 3d / 1d Reminder Templates', completed: true },
  ],
};
