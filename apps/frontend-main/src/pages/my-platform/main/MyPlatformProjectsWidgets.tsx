import { CuratorWidget } from './curator-widget/CuratorWidget';
import { StudentWidget } from './student-widget/StudentWidget';
import {usePreferencesStore} from "@/entities/user";
import { assertNever } from "@/shared/lib";

export const MyPlatformProjectsWidgets = () => {

  const preferredRoleType = usePreferencesStore(s => s.preferredRoleType)

  switch (preferredRoleType) {
    case 'Student':
      return <StudentWidget/>
    case 'Curator':
      return <CuratorWidget/>
    case 'Moderator':
    case null:
      return <></>
    default:
      return assertNever(preferredRoleType)
  }

}
