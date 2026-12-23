import restrict from '../../middlewares/restrict.js'
import requires from '../../middlewares/requires.js'

const FLAG_TO_MIDDLEWARE={restrict}
export default route => {
   const middlewares=Object.entries(FLAG_TO_MIDDLEWARE)
      .filter(([flagName])=>route[flagName])
      .map(([,middlewareFn])=>middlewareFn)
   middlewares.push(route.requires||requires(route))
   if(route.validator)middlewares.push(route.validator)
   return middlewares
}
