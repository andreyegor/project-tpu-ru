import styles from './ProjectInfo.module.css'
import { InfoTooltip } from '@/shared/ui/info-tooltip';
import { TooltipsText } from '@/shared/constants';
import { typeProjectsLabel, getProjectTagBackground, type ProjectCardData } from '@/entities/project';
import { PartnerRow } from '@/entities/partner';

type ProjectInfoProps = {
  data: ProjectCardData
};



export const ProjectInfo = ({ data }: ProjectInfoProps) => {

  const partner = data.partner;

  return (
    <div className={styles.projectMain} style={{ background: getProjectTagBackground(data.primaryTag.name) }}>
      <div className={styles.topLabel}>
        <div className={styles.mainInfo}>
          <div className={styles.tags}>
            <div className={styles.tag}>
              {data.primaryTag.name}
            </div>
            {
              data.tags.map(direction => (
                <div key={direction.id} className={styles.tag}>
                  {direction.name}
                </div>
              ))
            }
          </div>
        </div>
        <div className={styles.format}>
          {typeProjectsLabel(data.type)}
          <InfoTooltip
            title={TooltipsText.projectType.title}
            body={TooltipsText.projectType.body}
            size={'small'}
            pointer={'topRight'}
            className={styles.questionIcon}
            type={'help'}
          />
        </div>
      </div>

      <div className={styles.mainBlock}>
        {partner ? (
          <PartnerRow partner={partner} />
        ) : null}

        <p className={styles.description}>{data.meta.description}</p>
      </div>
    </div>
  );
};