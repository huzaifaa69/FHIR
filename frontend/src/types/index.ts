export interface User {
  id: string;
  email: string;
  firstName: string;
  lastName: string;
  roles: string[];
}

export interface Patient {
  id: string;
  fhirId: string;
  firstName: string;
  lastName: string;
  birthDate: string;
  gender: string;
  active: boolean;
  lastSyncedAt?: string;
  allergyCount?: number;
  highCriticalityAllergyCount?: number;
  lastVisitDate?: string | null;
  consentRecorded?: boolean;
}

export interface PatientConsent {
  patientId: string;
  consentRecorded: boolean;
  consentDate?: string | null;
  recordedBy?: string | null;
  note?: string | null;
  updatedAt?: string | null;
}

export interface AuthSessionResponse {
  expiresIn: number;
  idleTimeoutMinutes: number;
  user: User;
}

export interface Encounter {
  id: string;
  fhirId: string;
  status: string;
  classCode?: string;
  startTime: string;
  endTime: string;
}

export interface ActuatorInfoResponse {
  app?: {
    name?: string;
    version?: string;
    description?: string;
    disclaimer?: string;
  };
  environment?: {
    profiles?: string[];
    demoMode?: boolean;
    idleTimeoutMinutes?: number;
    requireConsent?: boolean;
  };
}

export interface Observation {
  id: string;
  fhirId: string;
  category: string;
  code: string;
  codeDisplay: string;
  value: string;
  unit: string;
  effectiveTime: string;
}

export interface Appointment {
  id: string;
  fhirId: string;
  status: string;
  description: string;
  startTime: string;
  endTime: string;
}

export interface Medication {
  id: string;
  fhirId: string;
  status: string;
  medicationCode: string;
  medicationDisplay: string;
  dosageInstruction?: string;
  authoredOn: string;
}

export interface Condition {
  id: string;
  fhirId: string;
  code?: string;
  display?: string;
  clinicalStatus?: string;
  verificationStatus?: string;
  onsetDate?: string;
  recordedDate?: string;
}

export interface Allergy {
  id: string;
  fhirId: string;
  substanceCode?: string;
  substanceDisplay?: string;
  clinicalStatus?: string;
  criticality?: string;
  reactionText?: string;
  recordedDate?: string;
}

export interface PagedResponse<T> {
  content: T[];
  totalElements: number;
  totalPages: number;
  size: number;
  number: number;
}

export interface AiSourceReference {
  resourceType: string;
  resourceId: string;
  date?: string;
}

export interface AiSummaryStatement {
  text: string;
  sources: AiSourceReference[];
  verified?: boolean;
  origin?: 'records' | 'ai';
  note?: string;
}

export interface AiSummaryResponse {
  auditLogId?: string;
  patientId: string;
  summary: string;
  statements?: AiSummaryStatement[];
  sources: AiSourceReference[];
  generatedBy: string;
  grounded: boolean;
  disclaimer?: string;
  generatedAt: string;
  cached?: boolean;
}

export interface AiSummaryRequest {
  question?: string;
  regenerate?: boolean;
}

export interface AiSummaryStatusResponse {
  status: 'pending' | 'ready' | 'failed' | 'idle';
  cached: boolean;
  summary?: AiSummaryResponse | null;
  error?: string | null;
  startedAt?: string | null;
  generatedAt?: string | null;
}
