import React, { useEffect } from "react";
import { useLocation } from "react-router-dom";
import { AvatarUploadModal } from '@/widgets/profile-header';
import { InviteUserModal } from '@/widgets/applications-panel';
import { MyHoursModal } from "@/widgets/scoring-table";
import { SelectCompetencyModal } from '@/features/my-competencies';
import { AddCheckpointsModal, SelectProjectLinksModal } from '@/features/create-project';
import {useModalStore} from "@/shared/model";
import type {ModalType} from "@/shared/types";
import {LinkModal} from "@/shared/ui/modals/link-modal";
import { ConfirmModal } from "@/shared/ui/modals/confirm-modal";
import { StartModal } from '@/features/profile-onboarding';
import { BlockedGradingModal } from "@/shared/ui/modals/blocked-grading-modal";
import { ComplaintModal } from '@/features/file-complaint';
import { ExcludeParticipantModal } from "@/shared/ui/modals/exclude-participant-modal";
import { GradingInfoModal } from "@/shared/ui/modals/grading-info-modal";

const MODAL_COMPONENTS : Record<NonNullable<ModalType>, React.ElementType> = {
  COMPETENCY_CHOICE: SelectCompetencyModal,
  LINK_UPDATE: LinkModal,
  CONFIRM_SAVE: ConfirmModal,
  CONFIRM_CANCEL: ConfirmModal,
  CONFIRM_ARCHIVE: ConfirmModal,
  ADD_CHECKPOINT: AddCheckpointsModal,
  ADD_LINK: LinkModal,
  SELECT_PROJECT_LINKS: SelectProjectLinksModal,
  AVATAR_UPLOAD: AvatarUploadModal,
  INVITE_USER: InviteUserModal,
  START_MODAL: StartModal,
  BLOCKED_GRADING: BlockedGradingModal,
  COMPLAINT_MODAL: ComplaintModal,
  MY_PROJECT_HOURS: MyHoursModal,
  EXCLUDE_PARTICIPANT: ExcludeParticipantModal,
  CONFIRM_EXCLUDE_PARTICIPANT: ExcludeParticipantModal,
  GRADING_INFO: GradingInfoModal,
  PARTICIPANTS_GRADING_INFO: GradingInfoModal,
}


export function ModalRoot() {
  const location = useLocation()
  const { activeModal, closeModal, modalProps } = useModalStore()

  useEffect(() => {
    if (activeModal) {
      closeModal()
    }
  }, [location.pathname])

  if (!activeModal) return null;

  const SpecificModal = MODAL_COMPONENTS[activeModal]

  return <SpecificModal isOpen={true} onClose={closeModal} {...(modalProps as Record<string, unknown>)} />
}
