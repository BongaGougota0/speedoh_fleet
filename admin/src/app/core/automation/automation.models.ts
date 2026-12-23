// Mirrors the scenario classes in automation_testing/.../quartz/Simulate*.java.
// Used as initial/fallback options while the scenarios endpoint is loading or unavailable.
export const AUTOMATION_SCENARIO_OPTIONS: readonly string[] = [
  'SimulateAdminDriverChat',
  'SimulateDriverAdminChat',
  'SimulateLiveDriverMonitoring',
  'SimulateOrderPlacement',
];

export interface CreateAutomationJobRequest {
  name: string;
  description: string | null;
  expression: string;
  clazzJndi: string;
}

export interface AutomationJobResponse {
  id: number;
  name: string;
  description: string | null;
  status: string;
  expression: string;
  clazzJndi: string;
}

export interface AutomationReport {
  id: string;
  name: string;
  description: string | null;
  status: string;
  created: string;
  completed: string | null;
  screenshotCount: number;
}

export interface AutomationScreenshot {
  index: number;
  message: string;
  imageUrl: string;
}

export interface AutomationPage<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  last: boolean;
}
