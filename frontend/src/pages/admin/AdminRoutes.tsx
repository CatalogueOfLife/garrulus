import { Navigate, Route, Routes } from 'react-router-dom';
import { NotFound } from '../../ui/NotFound';
import { AdminLayout } from './AdminLayout';
import { AdminJournalsPage } from './AdminJournalsPage';
import { AdminJournalPage } from './AdminJournalPage';
import { AdminCollectionsPage } from './AdminCollectionsPage';
import { AdminLookupPage } from './AdminLookupPage';
import { AdminLayersPage } from './AdminLayersPage';
import { AdminRoutesPage } from './AdminRoutesPage';
import { AdminStatusPage } from './AdminStatusPage';
import { AdminTasksPage } from './AdminTasksPage';

/** Everything under /admin (routes.tsx loads this file only there). */
export default function AdminRoutes() {
  return (
    <Routes>
      <Route element={<AdminLayout />}>
        <Route index element={<Navigate to="/admin/journals" replace />} />
        <Route path="journals" element={<AdminJournalsPage />} />
        <Route path="journals/:id" element={<AdminJournalPage />} />
        <Route path="collections" element={<AdminCollectionsPage />} />
        <Route path="lookups/:id" element={<AdminLookupPage />} />
        <Route path="routes" element={<AdminRoutesPage />} />
        <Route path="layers" element={<AdminLayersPage />} />
        <Route path="status" element={<AdminStatusPage />} />
        <Route path="tasks" element={<AdminTasksPage />} />
      </Route>
      <Route path="*" element={<NotFound title="Page not found">There is nothing at this address.</NotFound>} />
    </Routes>
  );
}
