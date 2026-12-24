import { Suspense } from 'react';
import { Loader } from '@mantine/core';
import { Route, Routes } from 'react-router-dom';
import { NotFound } from './ui/NotFound';
import { SearchPage } from './pages/SearchPage';
import { NamePage } from './pages/NamePage';
import { SourcePage } from './pages/SourcePage';
import { CollectionPage } from './pages/CollectionPage';
import { TaxonPage } from './pages/TaxonPage';
import { AccountPage } from './pages/AccountPage';
import { SignInPage } from './pages/SignInPage';
import { SignInVerifyPage } from './pages/SignInVerifyPage';
import { UnsubscribePage } from './pages/UnsubscribePage';
import { VerifyEmailPage } from './pages/VerifyEmailPage';
import { WorkPage } from './pages/WorkPage';
import { FollowingPage } from './pages/FollowingPage';
import { HitsPage } from './pages/HitsPage';
import { JournalsPage } from './pages/JournalsPage';
import { AboutPage } from './pages/AboutPage';
import { AttributionsPage } from './pages/AttributionsPage';
import { ProtocolsPage } from './pages/ProtocolsPage';
import { DesignPage } from './pages/DesignPage';
import { lazyPart } from './lazyPart';

/** The admin pages are a file of their own: only an admin's browser loads them. */
const AdminRoutes = lazyPart(() => import('./pages/admin/AdminRoutes'));

export function AppRoutes() {
  return (
    <Routes>
      <Route path="/" element={<SearchPage />} />
      <Route path="/taxon/:id" element={<TaxonPage />} />
      <Route path="/name/:id" element={<NamePage />} />
      <Route path="/work/:id" element={<WorkPage />} />
      <Route path="/source/:id" element={<SourcePage />} />
      <Route path="/collection/:slug" element={<CollectionPage />} />
      <Route path="/signin" element={<SignInPage />} />
      <Route path="/signin/verify" element={<SignInVerifyPage />} />
      <Route path="/verify-email" element={<VerifyEmailPage />} />
      <Route path="/account" element={<AccountPage />} />
      <Route path="/unsubscribe" element={<UnsubscribePage />} />
      <Route path="/following" element={<FollowingPage />} />
      <Route path="/journals" element={<JournalsPage />} />
      <Route path="/about" element={<AboutPage />} />
      <Route path="/attributions" element={<AttributionsPage />} />
      <Route path="/protocols" element={<ProtocolsPage />} />
      <Route path="/hits" element={<HitsPage />} />
      <Route path="/design" element={<DesignPage />} />
      <Route path="/admin/*" element={<Suspense fallback={<Loader size="sm" />}><AdminRoutes /></Suspense>} />
      <Route path="*" element={<NotFound title="Page not found">There is nothing at this address.</NotFound>} />
    </Routes>
  );
}
