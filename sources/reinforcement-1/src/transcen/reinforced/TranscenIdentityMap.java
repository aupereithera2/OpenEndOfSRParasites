package transcen.reinforced;

import java.lang.ref.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

final class TranscenIdentityMap<K,V> extends AbstractMap<K,V> {
    private final ReferenceQueue<K> transcenQueue=new ReferenceQueue<K>();
    private static final Object TRANSCEN_NULL=new Object();
    private final Map<TranscenIdentityKey,Object> transcenValues=new ConcurrentHashMap<TranscenIdentityKey,Object>();
    private interface TranscenIdentityKey{Object referent();}
    private static boolean transcenSame(TranscenIdentityKey key,Object other){
        if(key==other)return true;
        Object value=key.referent();
        return value!=null&&other instanceof TranscenIdentityKey&&value==((TranscenIdentityKey)other).referent();
    }
    private static final class TranscenKey<K> extends WeakReference<K> implements TranscenIdentityKey{
        final int hash;TranscenKey(K value,ReferenceQueue<K> queue){super(value,queue);hash=System.identityHashCode(value);}
        public Object referent(){return get();}
        public int hashCode(){return hash;}
        public boolean equals(Object other){return transcenSame(this,other);}
    }
    private static final class TranscenLookup implements TranscenIdentityKey{
        final Object value;TranscenLookup(Object value){this.value=value;}
        public Object referent(){return value;}
        public int hashCode(){return System.identityHashCode(value);}
        public boolean equals(Object other){return transcenSame(this,other);}
    }
    private void transcenClean(){
        Reference<? extends K> dead=transcenQueue.poll();
        if(dead==null)return;
        TranscenLens.transcenEnterInternal();
        try{
            do{transcenValues.remove(dead);}while((dead=transcenQueue.poll())!=null);
        }finally{TranscenLens.transcenExitInternal();}
    }

    boolean transcenHasEntries(){return !transcenValues.isEmpty();}
    @SuppressWarnings("unchecked") private V transcenValue(Object value){return value==TRANSCEN_NULL?null:(V)value;}
    public V get(Object key){return key==null||!transcenHasEntries()?null:transcenValue(transcenValues.get(new TranscenLookup(key)));}
    public boolean containsKey(Object key){return key!=null&&transcenHasEntries()&&transcenValues.containsKey(new TranscenLookup(key));}
    public synchronized V put(K key,V value){
        if(key==null)throw new NullPointerException("Identity key");
        TranscenLens.transcenEnterInternal();
        try{transcenClean();return transcenValue(transcenValues.put(new TranscenKey<K>(key,transcenQueue),value==null?TRANSCEN_NULL:value));}
        finally{TranscenLens.transcenExitInternal();}
    }
    public synchronized V remove(Object key){
        TranscenLens.transcenEnterInternal();
        try{transcenClean();return key==null?null:transcenValue(transcenValues.remove(new TranscenLookup(key)));}
        finally{TranscenLens.transcenExitInternal();}
    }
    public synchronized void clear(){
        TranscenLens.transcenEnterInternal();
        try{transcenValues.clear();while(transcenQueue.poll()!=null){}}
        finally{TranscenLens.transcenExitInternal();}
    }
    @SuppressWarnings("unchecked") public synchronized Set<Entry<K,V>> entrySet(){
        transcenClean();final List<Entry<K,V>> entries=new ArrayList<Entry<K,V>>();for(Entry<TranscenIdentityKey,Object> entry:transcenValues.entrySet()){K key=(K)entry.getKey().referent();if(key!=null)entries.add(new SimpleImmutableEntry<K,V>(key,transcenValue(entry.getValue())));}
        return new AbstractSet<Entry<K,V>>(){public int size(){return entries.size();}public Iterator<Entry<K,V>> iterator(){final Iterator<Entry<K,V>> cursor=entries.iterator();return new Iterator<Entry<K,V>>(){Entry<K,V> current;public boolean hasNext(){return cursor.hasNext();}public Entry<K,V> next(){current=cursor.next();return current;}public void remove(){if(current==null)throw new IllegalStateException();TranscenLens.transcenEnterInternal();try{TranscenIdentityMap.this.remove(current.getKey());cursor.remove();current=null;}finally{TranscenLens.transcenExitInternal();}}};}};
    }
}
