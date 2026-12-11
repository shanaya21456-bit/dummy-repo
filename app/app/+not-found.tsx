import { Redirect } from 'expo-router';

/** Unknown paths (including a hosted page's own URL) go to the start; the root Gate routes from there. */
export default function NotFound() {
  return <Redirect href="/" />;
}
