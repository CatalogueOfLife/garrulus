import type { MentionedIn, SubscriptionType } from '../api';
import { FeedLink } from './FeedLink';
import { FollowButton } from './FollowButton';

/** The page actions of anything one can follow: its public Atom feed and the Follow pill, always in this order. */
export function FollowActions({ type, target, label, feed, mentionedIn, newNamesOnly }: {
  type: SubscriptionType;
  target: string;
  label: string;
  feed: string;
  mentionedIn?: string[];
  /** The page filters by nomenclatural acts: a new follow starts with "Only new names". */
  newNamesOnly?: boolean;
}) {
  return (
    <>
      <FeedLink href={feed} />
      <FollowButton type={type} target={target} label={label} initialMentionedIn={mentionedIn as MentionedIn[] | undefined}
        initialNewNamesOnly={newNamesOnly} />
    </>
  );
}
