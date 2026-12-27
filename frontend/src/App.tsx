import { useLocation } from 'react-router-dom';
import { useTimeZoneProposal } from './auth/useTimeZoneProposal';
import { AppRoutes } from './routes';
import { Footer } from './ui/Footer';
import { Masthead } from './ui/Masthead';
import styles from './ui/frame.module.css';
import { useScrollToTop } from './useScrollToTop';

export function App() {
  useTimeZoneProposal();
  useScrollToTop();
  const { pathname } = useLocation();
  // the search page `/` renders its big masthead (with the display wordmark) and then its own main landmark
  if (pathname === '/') {
    return (
      <>
        <AppRoutes />
        <Footer />
      </>
    );
  }
  return (
    <>
      <Masthead variant="compact" />
      <main className={styles.main}>
        <AppRoutes />
      </main>
      <Footer />
    </>
  );
}
