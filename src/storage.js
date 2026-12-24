export class Store {
  constructor(storage){
    this.storage=storage
    this.db=storage.sql
    this.db.exec('CREATE TABLE IF NOT EXISTS data (kind TEXT, key TEXT, json TEXT, expires INTEGER, PRIMARY KEY(kind,key))')
    this.db.exec('CREATE INDEX IF NOT EXISTS expiry ON data(expires) WHERE expires IS NOT NULL')
  }
  get(kind,key){
    if(typeof key!=='string')return
    const item=this.db.exec('SELECT json FROM data WHERE kind=? AND key=? AND (expires IS NULL OR expires>?)',kind,key,Date.now()).toArray()[0]
    if(item)return JSON.parse(item.json)
  }
  set(kind,key,value,expires=null){
    this.db.exec('INSERT OR REPLACE INTO data VALUES(?,?,?,?)',kind,key,JSON.stringify(value),expires)
  }
  temp(kind,key,value,seconds){this.set(kind,key,value,Date.now()+seconds*1000)}
  del(kind,key){this.db.exec('DELETE FROM data WHERE kind=? AND key=?',kind,key)}
  list(kind){return this.db.exec('SELECT json FROM data WHERE kind=?',kind).toArray().map(r=>JSON.parse(r.json))}
  trash(id){this.set('trash',id,id);this.storage.setAlarm(Date.now()+2000)}
  discard(part){
    if(part.driveId)this.trash(part.driveId)
    this.del('part',part.key)
  }
  clearRoomData(){
    this.db.exec("DELETE FROM data WHERE kind IN ('file','stream','websocket','done','cancel','bot')")
  }
  expire(){
    this.db.exec('DELETE FROM data WHERE expires<=?',Date.now())
    for(const p of this.list('part'))if(p.until<Date.now())this.discard(p)
  }
}
