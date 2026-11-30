// @ts-check

/**
 * Reads before writing so Firestore can retry after a concurrent create.
 * The returned values include the existing transaction on a retry.
 * @template {{id: string | number}} T
 * @param {import('firebase/firestore').Transaction} transaction
 * @param {Array<{ref: import('firebase/firestore').DocumentReference, value: T}>} entries
 * @returns {Promise<T[]>}
 */
export async function writeMissingRecurringTransactions(transaction, entries){
  const snapshots=await Promise.all(entries.map(({ref})=>transaction.get(ref)));
  return entries.map(({ref,value},index)=>{
    const snapshot=snapshots[index];
    if(snapshot.exists()) return /** @type {T} */ ({...snapshot.data(),id:value.id});
    transaction.set(ref,value);
    return value;
  });
}
