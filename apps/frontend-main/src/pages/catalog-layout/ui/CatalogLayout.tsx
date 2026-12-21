import styles from './CatalogLayout.module.css';
import {Outlet} from "react-router-dom";

export function CatalogLayout() {

  return (
    <div className={styles.wrap}>
      <Outlet/>
    </div>
  );
}